#Requires -Version 7.2
# Inspect is read-only. Build and Full explicitly rebuild the current sources.
[CmdletBinding()]
param(
    [ValidateSet('Inspect', 'Build', 'Full')]
    [string] $Mode = 'Inspect',
    [switch] $Offline
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
$front = Join-Path $root 'frontend-v2'
$services = 'gateway', 'user', 'store', 'trade', 'inventory', 'agent'
$apps = 'customer', 'console', 'admin'
$missing = [System.Collections.Generic.List[string]]::new()

function Test-Phase3Requirement([bool]$Ready, [string]$Label, [string]$Group) {
    if ($Ready) { Write-Host "[OK] $Label" }
    else {
        $missing.Add($Group)
        Write-Host "[MISSING:$Group] $Label"
    }
}

function Show-Phase3Artifact([string]$Label, [string]$Path, [datetime]$InputTime) {
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) { Write-Host "[NOT BUILT] $Label" }
    elseif ((Get-Item -LiteralPath $Path).LastWriteTimeUtc -lt $InputTime) {
        Write-Host "[STALE] $Label - source files are newer"
    } else { Write-Host "[FOUND] $Label" }
}

function Get-Phase3Newest([string[]]$Paths) {
    $last = Get-ChildItem -LiteralPath $Paths -Recurse -File |
        Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
    if ($last) { return $last.LastWriteTimeUtc }
    return [datetime]::MinValue
}

function Invoke-Phase3Step([string]$Name, [scriptblock]$Command) {
    Write-Host ">>> $Name"
    & $Command
    if ($LASTEXITCODE -ne 0) { throw "$Name failed (exit $LASTEXITCODE)" }
}

Write-Host "Phase 3 / $Mode / $root"
foreach ($tool in 'java.exe', 'javac.exe', 'mvn.cmd', 'node.exe', 'npm.cmd') {
    Test-Phase3Requirement ($null -ne (Get-Command $tool -ErrorAction SilentlyContinue)) $tool 'Build'
}
Test-Phase3Requirement (Test-Path -LiteralPath "$front\node_modules\.bin\vite.cmd") 'frontend-v2 Vite' 'Build'
Test-Phase3Requirement (Test-Path -LiteralPath "$front\node_modules\unplugin-vue-components") 'component resolver' 'Build'
Test-Phase3Requirement (Test-Path -LiteralPath "$front\demo.mjs") 'isolated demo' 'Full'
foreach ($tool in 'mysql.exe', 'mysqld.exe', 'mysqldump.exe', 'pwsh.exe') {
    Test-Phase3Requirement ($null -ne (Get-Command $tool -ErrorAction SilentlyContinue)) $tool 'Full'
}
foreach ($file in 'run-phase1.ps1', 'phase1.mjs', 'phase2.mjs', 'phase3.mjs', 'phase3-business.mjs', 'phase3-upgrade.ps1', 'phase3-assets.mjs', 'phase3-runtime.ps1') {
    Test-Phase3Requirement (Test-Path -LiteralPath "$PSScriptRoot\$file" -PathType Leaf) $file 'Full'
}
$chrome = @($env:ProgramFiles, ${env:ProgramFiles(x86)}, $env:LOCALAPPDATA) |
    Where-Object { $_ -and (Test-Path -LiteralPath "$_\Google\Chrome\Application\chrome.exe") }
if (!$chrome) { Write-Host '[CHECK] Chrome channel not found in standard locations' }
else { Write-Host '[OK] Chrome' }

$browserModules = Join-Path (Split-Path $root) '.tools\browser\node_modules'
$previousNodePath = $env:NODE_PATH
Push-Location -LiteralPath $root
try {
    if (Test-Path -LiteralPath $browserModules) {
        $env:NODE_PATH = (@($browserModules, $previousNodePath) | Where-Object { $_ }) -join [IO.Path]::PathSeparator
    }
    if (Get-Command node.exe -ErrorAction SilentlyContinue) {
        node.exe -e "const p=require('node:path');require('node:module').createRequire(p.resolve('deploy/verify/phase2.mjs')).resolve('playwright-core',{paths:[p.resolve('frontend-v2'),p.resolve('../.tools/browser')]})" 2>$null
        Test-Phase3Requirement ($LASTEXITCODE -eq 0) 'playwright-core' 'Full'
    }
    $ports = @(33759) + (18100..18105) + (19181..19183)
    $busy = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners() |
        Where-Object { $_.Port -in $ports } | Select-Object -ExpandProperty Port -Unique
    Test-Phase3Requirement (!$busy) 'isolated ports 33759, 18100-18105 and 19181-19183' 'Full'
    if ($busy) { Write-Host "Busy ports: $($busy -join ', ')" }

    $common = Get-Phase3Newest @('backend/pom.xml', 'backend/ml-common/pom.xml', 'backend/ml-common/src/main')
    foreach ($name in $services) {
        $module = "backend/ml-$name"
        $updated = Get-Phase3Newest @("$module/pom.xml", "$module/src/main")
        if ($common -gt $updated) { $updated = $common }
        Show-Phase3Artifact "ml-$name.jar" "$module/target/ml-$name.jar" $updated
    }
    $shared = Get-Phase3Newest @("$front/package.json", "$front/package-lock.json", "$front/vite-components.js", "$front/packages")
    foreach ($app in $apps) {
        $path = "$front/apps/$app"
        $updated = Get-Phase3Newest @("$path/src", "$path/package.json", "$path/index.html", "$path/vite.config.js")
        if ($shared -gt $updated) { $updated = $shared }
        Show-Phase3Artifact "$app dist" "$path/dist/index.html" $updated
    }

    if ($Mode -eq 'Inspect') {
        Write-Host 'Inspection only. Timestamps do not prove a successful build or test run.'
        return
    }
    if ($missing.Contains('Build') -or ($Mode -eq 'Full' -and $missing.Contains('Full'))) {
        throw "Missing prerequisites for $Mode. See the entries marked MISSING."
    }

    & "$PSScriptRoot\phase3-runtime.ps1"
    $mavenArgs = @('-B', '-f', 'backend/pom.xml')
    if ($Offline) { $mavenArgs += '-o' }
    Invoke-Phase3Step 'package backend with tests' { mvn.cmd @mavenArgs package }
    Push-Location -LiteralPath $front
    $oldTemp = $env:TEMP
    $oldTmp = $env:TMP
    try {
        Invoke-Phase3Step 'frontend unit tests' { npm.cmd test }
        $env:TEMP = (New-Item -ItemType Directory -Force -Path "$front\.tmp-esbuild").FullName
        $env:TMP = $env:TEMP
        Invoke-Phase3Step 'build customer, console, admin' { npm.cmd run build }
        Invoke-Phase3Step 'entry assets and largest chunks' { node.exe "$PSScriptRoot\phase3-assets.mjs" --check }
    } finally {
        $env:TEMP = $oldTemp
        $env:TMP = $oldTmp
        Pop-Location
    }
    if ($Mode -eq 'Full') {
        if (!(Select-String -Quiet -SimpleMatch 'phase3.mjs' -LiteralPath "$PSScriptRoot\phase2.mjs")) {
            Write-Warning 'Check the browser test entrypoint for the agent suite. Do not assume agent coverage.'
        }
        Invoke-Phase3Step 'isolated API and browser regression' {
            pwsh.exe -NoProfile -File "$PSScriptRoot\run-phase1.ps1" -Frontend
        }
    }
    Write-Host "PASS $Mode. Check the cases in .codex/phase3-acceptance.md separately."
} finally {
    $env:NODE_PATH = $previousNodePath
    Pop-Location
}
