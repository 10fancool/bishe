# Run in a separate PowerShell process after packaging the backend.
#Requires -Version 7.2
param([switch]$Frontend, [string]$SnapshotPath, [switch]$Demo, [switch]$Load50, [switch]$PlanChecks)
$dedicated = $Load50 -or $PlanChecks
if (($Load50 -and $PlanChecks) -or ($dedicated -and ($Frontend -or $Demo -or $SnapshotPath))) {
    throw 'Choose only one isolated mode.'
}
if ($dedicated -and (Get-ChildItem Env: | Where-Object Name -Match '^(SPRING_|ML_AGENT_|JAVA_TOOL_OPTIONS$|JDK_JAVA_OPTIONS$|_JAVA_OPTIONS$|NODE_OPTIONS$)')) {
    throw 'Run in a clean shell without application or runtime overrides.'
}
if ($Demo -and ($SnapshotPath -or $Frontend)) { throw 'Demo requires a fresh standalone test instance.' }
if ($SnapshotPath -and $Frontend) { throw 'Snapshot checks never start application services.' }
$ErrorActionPreference = 'Stop'
$OutputEncoding = [System.Text.UTF8Encoding]::new($false)
$rootPath = (Resolve-Path "$PSScriptRoot\..\..").Path
$envRoot = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
$sessionName = 'ml-phase1-' + [guid]::NewGuid().ToString('N')
$w = Join-Path $envRoot $sessionName
$ports = @(33759) + (18100..18105)
if ($Frontend -or $Demo) { $ports += (19181..19183) }
$busy = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
if ($busy | Where-Object { $_.Port -in $ports }) { throw 'Isolated database, service or preview port already in use.' }
$server = (Get-Command mysqld.exe).Source
$basedir = Split-Path (Split-Path $server)
$apps = @()
$mysqlProcess = $null
$passed = $false
$previous = @{}
foreach ($key in @('ML_TEST_DATADIR','MYSQL_PWD','LLM_API_KEY','LLM_BASE_URL','JWT_SECRET',
    'ML_INTERNAL_TOKEN','UPLOAD_DIR','SPRING_DATASOURCE_URL','SPRING_DATASOURCE_PASSWORD','SPRING_DATASOURCE_USERNAME')) {
    $previous[$key] = [Environment]::GetEnvironmentVariable($key)
}
New-Item -ItemType Directory -Path $w | Out-Null
Push-Location $rootPath
try {
    $env:ML_TEST_DATADIR = Join-Path $w 'data'
    $env:MYSQL_PWD = [guid]::NewGuid().ToString('N')
    $initFile = Join-Path $w 'init.sql'
    "ALTER USER 'root'@'localhost' IDENTIFIED BY '$env:MYSQL_PWD';" | Set-Content -Encoding ascii -LiteralPath $initFile
    $argsDB = @('--no-defaults',"--basedir=$basedir","--datadir=$env:ML_TEST_DATADIR","--tmpdir=$w",
        '--bind-address=127.0.0.1','--port=33759','--mysqlx=OFF','--secure-file-priv=NULL','--skip-log-bin','--event-scheduler=OFF',
        '--innodb-buffer-pool-size=48M','--character-set-server=utf8mb4','--collation-server=utf8mb4_general_ci',
        '--default-time-zone=+08:00','--console')
    & $server @argsDB --initialize-insecure *> "$w\init.log"
    if ($LASTEXITCODE) { throw 'Cannot initialize test server' }
    $options = ($argsDB + "--init-file=$initFile" | ForEach-Object { '"' + $_ + '"' }) -join ' '
    $mysqlProcess = Start-Process -FilePath $server -ArgumentList $options -PassThru -WindowStyle Hidden `
        -WorkingDirectory $w -RedirectStandardError "$w\server.log" -RedirectStandardOutput "$w\stdout.log"
    $client = @('--no-defaults','--protocol=tcp','-h127.0.0.1','--port=33759','-uroot','--batch','--raw','--skip-column-names')
    for ($i = 0; $i -lt 30; $i++) {
        Start-Sleep -Milliseconds 500
        if ($mysqlProcess.HasExited) { throw 'Test MySQL exited' }
        $dir = mysql.exe @client --connect-timeout=1 --execute='SELECT @@datadir' 2>$null
        if (!$LASTEXITCODE -and "$dir" -eq "$env:ML_TEST_DATADIR\") { break }
    }
    if ("$dir" -ne "$env:ML_TEST_DATADIR\") { throw 'Unexpected test datadir' }
    Remove-Item -LiteralPath $initFile
    if ($SnapshotPath) {
        # Only restore a trusted local v51 mysqldump to the freshly initialized test server.
        if (!$mysqlProcess -or $mysqlProcess.HasExited) { throw 'Test database is unavailable' }
        $inputFile = (Get-Item -LiteralPath $SnapshotPath -ErrorAction Stop).FullName
        $restore = Start-Process -FilePath (Get-Command mysql.exe).Source -WindowStyle Hidden -Wait -PassThru `
            -ArgumentList ($client + @('--binary-mode','--default-character-set=utf8mb4')) `
            -RedirectStandardInput $inputFile -RedirectStandardError "$w\restore.err"
        if ($restore.ExitCode) { throw 'Snapshot restore failed' }
        & "$PSScriptRoot\phase3-upgrade.ps1" -ExistingCopy
        $passed = $true
        return
    }
    if ($PlanChecks) { & "$PSScriptRoot\plan-preflight.ps1" }
    else { & "$PSScriptRoot\..\database\migrate.ps1" -Mode InitDemo -Port 33759 | Out-Null }
    Write-Output 'PASS clean database initialization'
    if ($Frontend) { & "$PSScriptRoot\phase3-upgrade.ps1" }
    $env:LLM_API_KEY=""
    $env:LLM_BASE_URL='http://127.0.0.1:1'
    $env:JWT_SECRET=($env:MYSQL_PWD+$env:MYSQL_PWD+$env:MYSQL_PWD)
    $env:ML_INTERNAL_TOKEN=$env:MYSQL_PWD+'internal'
    $env:UPLOAD_DIR="$w\uploads"
    $images = New-Item -ItemType Directory -Path "$w\uploads\products" -Force
    # Only public catalog fixtures named by the seed SQL, never user uploads.
    $paths = Get-ChildItem -Path "$PSScriptRoot\..\database" -Recurse -Filter '*.sql' |
        Select-String -AllMatches -Pattern '/api/trade/images/([a-z0-9-]+\.jpg)' |
        ForEach-Object { $_.Matches } | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique
    foreach ($file in $paths) {
        Copy-Item -LiteralPath "$rootPath\uploads\products\$file" -Destination $images.FullName
    }
    $java=(Get-Command java.exe).Source
    $services=@('gateway','user','store','trade','inventory','agent')
    foreach($svc in $services) {
      $port=18100+[array]::IndexOf($services,$svc)
      $root="$w\$svc"
      New-Item -Path $root -ItemType Directory -Force | Out-Null
      $source=Get-Content -Encoding utf8 -Raw "backend/ml-$svc/src/main/resources/application-local.yml"
      $source=$source.Replace(':808',':1810').Replace(':3306',':33759') -replace '(?m)^    password:.+$','    password: ${SPRING_DATASOURCE_PASSWORD}'
      $source| Set-Content "$root\application-local.yml" -Encoding utf8
      if ($svc -ne 'gateway'){
         if($source -notmatch '(?m)^    url: (jdbc:mysql://127.0.0.1:33759/[^\s]+)'){throw "Unexpected JDBC URL"}
         $env:SPRING_DATASOURCE_URL=$Matches[1]
         $env:SPRING_DATASOURCE_PASSWORD=$env:MYSQL_PWD
         $env:SPRING_DATASOURCE_USERNAME='root'
      }
      $jar=(Resolve-Path "backend/ml-$svc/target/ml-$svc.jar").Path
      $params = @('-Xmx200m','-Xms32m','-XX:ActiveProcessorCount=2','-Dfile.encoding=UTF-8','-Duser.timezone=Asia/Shanghai','-jar',('"' + $jar + '"'),'--spring.profiles.active=local','--server.address=127.0.0.1',"--server.port=$port",'--ml.order.retry-ms=1000','--ml.order.recycle-interval-ms=3000','--ml.order.recycle-initial-ms=3000','--spring.datasource.hikari.minimum-idle=1','--spring.datasource.hikari.maximum-pool-size=12','--spring.jmx.enabled=false')
      $proc = Start-Process -FilePath $java -ArgumentList $params -PassThru -WindowStyle Hidden -WorkingDirectory $root -RedirectStandardOutput "$root\java.log" -RedirectStandardError "$root\error.log"
      $apps += $proc
    }
    for ($attempt = 0; $attempt -lt 90; $attempt++) {
        if ($apps | Where-Object HasExited) { throw 'Test service exited during startup' }
        $ready = @($services | Where-Object { Select-String -Quiet -Pattern 'Started \w+Application in ' -LiteralPath "$w\$_\java.log" })
        if ($ready.Count -eq $services.Count) { break }
        Start-Sleep -Seconds 1
    }
    if ($ready.Count -ne $services.Count) { throw 'Test services did not start' }
    Write-Output 'PASS six local services started'
    if ($dedicated) {
        foreach ($app in $apps) {
            $listener = Get-NetTCPConnection -LocalPort (18100 + [array]::IndexOf($apps,$app)) -State Listen -ErrorAction Stop
            if ($app.HasExited -or $listener.Count -ne 1 -or $listener.LocalAddress -ne '127.0.0.1' -or $listener.OwningProcess -ne $app.Id) {
                throw 'Expected exclusive loopback listeners owned by this test run.'
            }
        }
        if ($Load50) {
            node.exe "$PSScriptRoot\load50\run.mjs"
            if ($LASTEXITCODE) { throw 'Load50 results did not meet the verification criteria.' }
        } else {
            node.exe "$PSScriptRoot\plan-checks.mjs" ready
            if ($LASTEXITCODE) { throw 'Plan checks failed' }
            # Stop only the inventory child created above, using its process handle.
            $inventory = $apps[[array]::IndexOf($services, 'inventory')]
            if ($inventory.HasExited) { throw 'Test inventory exited unexpectedly' }
            $inventory.Kill()
            $inventory.WaitForExit()
            node.exe "$PSScriptRoot\plan-checks.mjs" fallback
            if ($LASTEXITCODE) { throw 'Inventory outage check failed' }
        }
        $passed = $true
        return
    }
    if (!$Demo) {
        $suiteArgs = @()
        if ($Frontend) { $suiteArgs += "--frontend" }
        node.exe "$PSScriptRoot\phase1.mjs" @suiteArgs
        if ($LASTEXITCODE) { throw 'Isolated API or browser test failed' }
    }
    if ($Demo -or $Frontend) {
        $demoArgs = @()
        if (!$Demo) { $demoArgs += '--smoke' }
        node.exe "$rootPath\frontend-v2\demo.mjs" @demoArgs
        if ($LASTEXITCODE) { throw 'Demo verification failed' }
    }
    $passed = $true
} finally {
    Pop-Location
    foreach ($app in $apps) {
        if (!$app.HasExited) { $app.Kill(); $app.WaitForExit() }
    }
    if ($mysqlProcess -and !$mysqlProcess.HasExited) {
        if ("$dir" -eq "$env:ML_TEST_DATADIR\") { mysql.exe @client --execute='SHUTDOWN' 2>$null | Out-Null }
        if (!$mysqlProcess.WaitForExit(15000)) { $mysqlProcess.Kill(); $mysqlProcess.WaitForExit() }
    }
    foreach ($key in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($key, $previous[$key])
    }
    # Only the exact direct child created by this run may be cleaned up.
    $resolved = (Resolve-Path -LiteralPath $w).Path
    $expectedRoot = (Resolve-Path -LiteralPath $envRoot).Path.TrimEnd('\')
    if (($passed -or ($SnapshotPath -and (!$mysqlProcess -or $mysqlProcess.HasExited))) -and (Split-Path $resolved) -eq $expectedRoot -and
        (Split-Path $resolved -Leaf) -eq $sessionName -and !(Get-Item -LiteralPath $resolved).LinkType) {
        Remove-Item -LiteralPath $resolved -Recurse -Force
        Write-Output 'PASS test processes and temporary files cleaned up'
    } else {
        Write-Output "Test files retained for diagnosis in $w"
    }
}
