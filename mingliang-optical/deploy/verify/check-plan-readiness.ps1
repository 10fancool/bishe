#Requires -Version 7.2
# Offline only. Never open local key files, backups or the business databases.
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
function Read-Source([string]$Name) { Get-Content -LiteralPath (Join-Path $root $Name) -Raw -Encoding utf8 }
function Confirm-Source([string]$Name, [string[]]$Markers) {
    $source = Read-Source $Name
    foreach ($marker in $Markers) {
        if (!$source.Contains($marker)) { throw "Review $Name before using this checklist." }
    }
}

foreach ($name in 'mysql.exe','mysqldump.exe','mysqld.exe','java.exe','node.exe') {
    $null = Get-Command $name -ErrorAction Stop
}
foreach ($file in 'deploy/database/migrate.ps1','deploy/verify/run-phase1.ps1','deploy/verify/plan-preflight.ps1',
    'deploy/verify/phase3-upgrade.ps1','start-local.ps1','stop-local.ps1') {
    $errors = $null
    [void][System.Management.Automation.Language.Parser]::ParseFile((Join-Path $root $file), [ref]$null, [ref]$errors)
    if ($errors) { throw "$file does not parse" }
}
Confirm-Source 'backend/ml-agent/src/main/resources/application.yml' @('LLM_BASE_URL','LLM_API_KEY','LLM_MODEL','LLM_TIMEOUT_SECONDS')
Confirm-Source 'backend/ml-agent/src/main/java/com/mingliang/agent/llm/LlmClient.java' @('probeClient.post()', '/chat/completions', '"max_tokens", 1')
Confirm-Source 'deploy/verify/run-phase1.ps1' @('http://127.0.0.1:1', '$env:LLM_API_KEY=""', '--bind-address=127.0.0.1','--server.address=127.0.0.1')
Confirm-Source 'deploy/database/migrate.ps1' @('52_manual_stock_request.sql','--single-transaction','--triggers','--routines','--events',
    '$dump = Save-LocalBackup','Compare-Object $old $new','--no-defaults')
Confirm-Source 'deploy/verify/phase3-upgrade.ps1' @('Expected an isolated version 51 snapshot','Restore failed','Restored original field digests differ','Reconciliation changed')
Confirm-Source 'deploy/database/verify/preflight-52.sql' @('START TRANSACTION READ ONLY','exact_v51','missing_numbers','expected_legacy_keys')
Confirm-Source 'deploy/database/migration/52_manual_stock_request.sql' @('CREATE TABLE IF NOT EXISTS manual_stock_request','SELECT DISTINCT TRIM(biz_no)','VALUES(52,')
Confirm-Source 'start-local.ps1' @('START TRANSACTION READ ONLY','version_no IN (50,51,52,53)','manual_stock_request','portal\server.js')
Confirm-Source 'portal/index.html' @(':5181/',':5182/',':5183/')
if ((Test-Path "$root\frontend-v2\apps\portal") -or (Test-Path "$root\portal\package.json")) { throw 'Review portal build requirements' }
git -C $root check-ignore -q agent.env
if ($LASTEXITCODE) { throw 'Check local key-file exclusions' }
$inputNames = @('deploy/database/migration/52_manual_stock_request.sql','deploy/database/migrate.ps1','deploy/database/verify/preflight-52.sql',
    'deploy/verify/phase3-upgrade.ps1','deploy/verify/run-phase1.ps1','backend/ml-agent/src/main/resources/application.yml')
$hashes = [ordered]@{}
foreach ($name in $inputNames) { $hashes[$name] = (Get-FileHash -LiteralPath (Join-Path $root $name)).Hash }
[ordered]@{
    checkedAt = (Get-Date -Format o)
    scope = 'Offline source/CLI checks only. No business DB, dump, API or model calls.'
    checks = 'PASS'
    portal = 'static portal/server.js -> customer, console, admin'
    ignoredLocalModelFilePresent = (Test-Path -LiteralPath "$root\agent.env" -PathType Leaf)
    processConfigNamesPresent = @('LLM_BASE_URL','LLM_MODEL','LLM_API_KEY','LLM_TIMEOUT_SECONDS' | Where-Object { Test-Path "Env:$_" })
    modelProbe = 'POST chat/completions; skip until authorized and zero additional cost confirmed'
    businessUpgrade = 'HOLD pending authorization, validated copy, rollback artifacts and write window'
    sourceSha256 = $hashes
} | ConvertTo-Json -Depth 3
