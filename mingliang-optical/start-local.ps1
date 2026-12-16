# 本机开发启动。已有库只做只读检查，迁移和备份由 deploy/database/migrate.ps1 单独执行。
# 运行 pwsh -NoProfile -File start-local.ps1 -CheckOnly 可检查启动条件。
[CmdletBinding()]
param([switch]$CheckOnly, [switch]$Demo)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$backend = Join-Path $root 'backend'
$logDir = Join-Path $root 'logs'
$front = Join-Path $root 'frontend-v2'
if ($CheckOnly -and $Demo) { throw '请选择启动检查或演示模式。' }
foreach ($tool in @('node.exe', 'npm.cmd', 'mysql.exe')) {
    if (!(Get-Command $tool -ErrorAction SilentlyContinue)) { throw "未找到 $tool，请安装并配置 PATH。" }
}
$nodeMajor = [int](node.exe -p 'process.versions.node.split(".")[0]')
if ($LASTEXITCODE -or $nodeMajor -lt 20) { throw '需要 Node.js 20 或以上版本。' }

if ($Demo) {
    if (!(Get-Command mvn.cmd -ErrorAction SilentlyContinue)) { throw '未找到 Maven。' }
    & mvn.cmd -B -ntp -f "$backend/pom.xml" '-DskipTests' package
    if ($LASTEXITCODE) { throw '后端打包失败。' }
    & npm.cmd --prefix $front ci
    if ($LASTEXITCODE) { throw '前端依赖安装失败。' }
    & npm.cmd --prefix $front run build
    if ($LASTEXITCODE) { throw '前端构建失败。' }
    & pwsh.exe -NoProfile -File "$root/deploy/verify/run-phase1.ps1" -Demo
    exit $LASTEXITCODE
}


# ---- 1. 找 JDK 17 ----
$java = $null
if ($env:JAVA_HOME) {
    $candidate = Join-Path $env:JAVA_HOME 'bin\java.exe'
    if (Test-Path $candidate) { $java = $candidate }
}
if (-not $java) {
    $jdk = Get-ChildItem "$env:USERPROFILE\.jdks" -Directory -ErrorAction SilentlyContinue |
           Where-Object { $_.Name -like 'temurin-17*' } | Select-Object -First 1
    if ($jdk) { $java = Join-Path $jdk.FullName 'bin\java.exe' }
}
if (-not $java -or -not (Test-Path $java)) {
    Write-Host '未找到 JDK 17，请安装后设置 JAVA_HOME' -ForegroundColor Red
    exit 1
}
Write-Host "JDK: $java" -ForegroundColor DarkGray

# ---- 2. 只读检查本机库存库，缺少迁移时不启动写服务 ----
$config = Get-Content -LiteralPath "$backend\ml-inventory\src\main\resources\application-local.yml" -Raw -Encoding utf8
if ($config -notmatch 'jdbc:mysql://127\.0\.0\.1:3306/ml_inventory\?' -or ($env:SPRING_DATASOURCE_URL -and $env:SPRING_DATASOURCE_URL -notmatch '^jdbc:mysql://127\.0\.0\.1:3306/ml_inventory(\?|$)')) {
    throw '检测到自定义数据库地址，请单独核对连接配置和版本。此脚本用于本机 3306。'
}
$dbUser = ([regex]::Match($config, '(?m)^    username:\s*([^\r\n]+)')).Groups[1].Value.Trim()
if ($env:SPRING_DATASOURCE_USERNAME) { $dbUser = $env:SPRING_DATASOURCE_USERNAME }
$previousPwd = $env:MYSQL_PWD
try {
    $env:MYSQL_PWD = if ($env:SPRING_DATASOURCE_PASSWORD) { $env:SPRING_DATASOURCE_PASSWORD } else {
        ([regex]::Match($config,'(?m)^    password:\s*([^\r\n]+)')).Groups[1].Value.Trim().Trim('"').Trim("'")
    }
    $dbChecks = @(mysql.exe --no-defaults --protocol=tcp '-h127.0.0.1' --port=3306 "-u$dbUser" --connect-timeout=3 --batch --skip-column-names --execute="START TRANSACTION READ ONLY; SELECT @@version; SELECT (SELECT COUNT(*) FROM ml_trade.schema_migration WHERE version_no IN (50,51,52,53)) + (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='ml_inventory' AND table_name='manual_stock_request'); SELECT EXISTS(SELECT 1 FROM ml_store.schedule_slot WHERE status=1 AND booked<capacity AND TIMESTAMP(work_date,start_time)>NOW()); COMMIT;")
    if ($LASTEXITCODE) { throw '无法核对本地库，请检查 MySQL 和连接配置。' }
} finally { $env:MYSQL_PWD = $previousPwd }
$ready = $dbChecks.Count -eq 3 -and $dbChecks[0] -match '^([89]|\d{2,})\.' -and $dbChecks[1] -eq '5'
if (!$ready) { Write-Warning '本地库缺少 50 至 53 迁移（含 V53 历史数据对账修复）或人工库存请求表。请先核对备份并运行迁移/修复方案。禁止对已有库运行 InitDemo。' }
if ($ready -and $dbChecks[2] -eq '0') { Write-Warning '当前业务库暂无可约号源，可在门店工作台批量放号。独立演示可使用 -Demo。' }
# ---- 3. 启动 6 个服务 ----
$portOf = @{ user = 8081; inventory = 8084; store = 8082; trade = 8083; agent = 8085; gateway = 8080 }
$apps = @('user', 'inventory', 'store', 'trade', 'agent', 'gateway')

. "$root\deploy\local-process.ps1"
$owned = @(Get-MlLocalProcess $root | Select-Object -ExpandProperty ProcessId)
foreach ($a in $apps) {
    if (!(Test-Path -LiteralPath "$backend\ml-$a\target\ml-$a.jar")) {
        Write-Warning "缺少 ml-$a.jar，请先运行 mvn -f backend/pom.xml package"
        $ready = $false
    }
}
$localPorts = @($portOf.Values) + (5180..5183)
foreach ($listener in (Get-NetTCPConnection -State Listen -ErrorAction Stop)) {
    if ($listener.LocalPort -in $localPorts -and $listener.OwningProcess -notin $owned) {
        Write-Warning "端口 $($listener.LocalPort) 已被其他进程占用，未改动该进程。"
        $ready = $false
    }
}
if ($CheckOnly) {
    if ($ready) { Write-Output '本地库、端口和后端制品检查通过。未启动服务。' }
    else { Write-Output '本地启动条件未满足。未启动服务。'; exit 1 }
    return
}
if (!$ready) { throw '本地启动条件未满足。未启动服务。' }
New-Item -ItemType Directory -Force $logDir | Out-Null
foreach ($a in $apps) {
    if (Get-NetTCPConnection -LocalPort $portOf[$a] -State Listen -ErrorAction SilentlyContinue) {
        Write-Host "ml-$a 已在运行" -ForegroundColor DarkGray
        continue
    }
    $jar = Join-Path $backend "ml-$a\target\ml-$a.jar"
    Start-Process -FilePath $java `
        -ArgumentList @('-jar', "`"$jar`"", '--spring.profiles.active=local') `
        -WorkingDirectory $root `
        -RedirectStandardOutput (Join-Path $logDir "$a.out") `
        -RedirectStandardError  (Join-Path $logDir "$a.err") `
        -WindowStyle Hidden
    Write-Host "启动 ml-$a ..." -ForegroundColor Cyan
}

# ---- 4. 等待端口就绪 ----
$ports = @{ 8081 = 'ml-user'; 8084 = 'ml-inventory'; 8082 = 'ml-store'; 8083 = 'ml-trade'; 8085 = 'ml-agent'; 8080 = 'ml-gateway' }
$deadline = (Get-Date).AddSeconds(90)
foreach ($p in $ports.Keys) {
    while ((Get-Date) -lt $deadline) {
        $conn = Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue
        if ($conn) { break }
        Start-Sleep -Milliseconds 800
    }
}

Write-Host ''
Write-Host '===== 启动结果 =====' -ForegroundColor Green
foreach ($p in 8080, 8081, 8082, 8083, 8084, 8085) {
    $conn = Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue
    $name = if ($ports.ContainsKey($p)) { $ports[$p] } else { '' }
    if ($conn) { Write-Host ("  {0,-14} :{1}  UP" -f $name, $p) -ForegroundColor Green }
    else       { Write-Host ("  {0,-14} :{1}  DOWN  -> 查看 logs\{2}.out" -f $name, $p, $name.Replace('ml-','')) -ForegroundColor Red }
}

Write-Host ''
Write-Host '===== 启动前端（frontend-v2 三端）=====' -ForegroundColor Green

if ($ports.Keys | Where-Object { !(Get-NetTCPConnection -LocalPort $_ -State Listen -ErrorAction SilentlyContinue) }) { throw "后端启动未完成，请先检查 logs。" }
# 端口：顾客 5181 / 店铺 5182 / 管理 5183；统一入口页仍在 5180。
$v2Root = Join-Path $root 'frontend-v2'
$frontends = @(
    @{ workspace = '@ml/customer'; port = 5181; name = '顾客端' },
    @{ workspace = '@ml/console';  port = 5182; name = '店铺端' },
    @{ workspace = '@ml/admin';    port = 5183; name = '管理端' }
)

if (-not (Test-Path (Join-Path $v2Root 'node_modules\unplugin-vue-components'))) {
    Write-Host '  frontend-v2 依赖未安装，正在执行 npm install ...' -ForegroundColor Yellow
    $install = Start-Process -FilePath 'npm.cmd' -ArgumentList @('install') -WorkingDirectory $v2Root -Wait -PassThru -WindowStyle Hidden
    if ($install.ExitCode) { throw '前端依赖安装失败' }
}

foreach ($f in $frontends) {
    if (-not (Get-NetTCPConnection -LocalPort $f.port -State Listen -ErrorAction SilentlyContinue)) {
        $safe = $f.workspace.Replace('@ml/', 'v2-')
        $appRoot = Join-Path "$v2Root\apps" ($f.workspace.Replace('@ml/', ''))
        Start-Process -FilePath 'node.exe' -ArgumentList @("`"$v2Root\node_modules\vite\bin\vite.js`"", '--config', "`"$appRoot\vite.config.js`"") -WorkingDirectory $appRoot `
            -RedirectStandardOutput (Join-Path $logDir "$safe.out") `
            -RedirectStandardError  (Join-Path $logDir "$safe.err") -WindowStyle Hidden
        Write-Host "  启动 $($f.name) ($($f.workspace), :$($f.port)) ..." -ForegroundColor Cyan
    } else {
        Write-Host "  $($f.name) 已在运行" -ForegroundColor DarkGray
    }
}

# 统一入口页
if (-not (Get-NetTCPConnection -LocalPort 5180 -State Listen -ErrorAction SilentlyContinue)) {
    $portal = Join-Path $root 'portal\server.js'
    if (Test-Path $portal) {
        Start-Process -FilePath 'node.exe' -ArgumentList @("`"$portal`"") `
            -RedirectStandardOutput (Join-Path $logDir 'portal.out') `
            -RedirectStandardError  (Join-Path $logDir 'portal.err') -WindowStyle Hidden
        Write-Host '  启动统一入口页 ...' -ForegroundColor Cyan
    }
}

# 检查 HTTP 响应，端口监听并不表示服务已完成启动。
$checks = @((8081..8085 | ForEach-Object { "http://127.0.0.1:$_/actuator/health" })) +
    @('http://localhost:5180', 'http://localhost:5181', 'http://localhost:5182', 'http://localhost:5183',
    'http://localhost:8080/api/store/public/stores', 'http://localhost:8080/api/trade/public/products?page=1&size=1')
$deadline = (Get-Date).AddSeconds(40)
foreach ($url in $checks) {
    do {
        try {
            $reply = Invoke-WebRequest -UseBasicParsing -Uri $url -TimeoutSec 4
            if ($url -match '/api/' -and ($reply.Content | ConvertFrom-Json).code -ne 0) { throw '业务接口未就绪' }
            if ($url -match '/actuator/health$' -and ($reply.Content | ConvertFrom-Json).status -ne 'UP') { throw '服务未就绪' }
            Write-Host "通过 $url"
            break
        } catch {
            if ((Get-Date) -gt $deadline) { throw "未通过 HTTP 检查 $url ，请检查 logs 目录。" }
            Start-Sleep -Milliseconds 500
        }
    } while ($true)
}
Write-Host '统一入口 http://localhost:5180  顾客 5181  门店 5182  管理 5183' -ForegroundColor Green
