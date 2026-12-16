# Static checks only. Do not launch or stop the user's local installation.
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot\..\..").Path
. "$root\deploy\local-process.ps1"
foreach ($script in 'start-local.ps1','stop-local.ps1','deploy\database\migrate.ps1','deploy\verify\run-phase1.ps1','deploy\verify\phase3-upgrade.ps1') {
    $parseErrors = $null
    [void][System.Management.Automation.Language.Parser]::ParseFile((Join-Path $root $script), [ref]$null, [ref]$parseErrors)
    if ($parseErrors.Count) { throw "$script did not parse" }
}
$launch = "java.exe -jar ""$root\backend\ml-user\target\ml-user.jar"" --spring.profiles.active=local"
if (!(Test-MlProcessCommand $root java.exe $launch) -or
    (Test-MlProcessCommand $root java.exe $launch.Replace('=local','=prod')) -or
    (Test-MlProcessCommand $root java.exe $launch.Replace($root,"$root-other")) -or
    (Test-MlProcessCommand $root java.exe 'java -jar unrelated.jar')) { throw 'Incorrect Java process scope' }
$vite = "node.exe ""$root\frontend-v2\node_modules\vite\bin\vite.js"" --config ""$root\frontend-v2\apps\customer\vite.config.js"""
if (!(Test-MlProcessCommand $root node.exe $vite) -or
    !(Test-MlProcessCommand $root node.exe "node.exe ""$root\portal\server.js""") -or
    (Test-MlProcessCommand $root node.exe $vite.Replace($root,"$root-other")) -or
    (Test-MlProcessCommand $root node.exe 'node.exe unrelated.js --port 5181')) { throw 'Incorrect Node process scope' }
Write-Output 'PASS PowerShell syntax and local process ownership checks'
