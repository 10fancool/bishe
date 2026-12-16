# Called by run-phase1.ps1 -PlanChecks only. Stop BEFORE applying 52 for a distinct v51 preflight.
$ErrorActionPreference = 'Stop'
function Invoke-PlanSql([string]$Statement) {
    $value = $Statement | mysql.exe @client --default-character-set=utf8mb4
    if ($LASTEXITCODE) { throw 'Isolated check failed' }
    return $value
}
if (!$mysqlProcess -or $mysqlProcess.HasExited -or $w -ne (Join-Path $envRoot $sessionName) -or
    $sessionName -notmatch '^ml-phase1-[a-f0-9]{32}$' -or
    (Invoke-PlanSql 'SELECT @@port') -ne '33759' -or (Invoke-PlanSql 'SELECT @@datadir') -ne "$w\data\" -or
    (Invoke-PlanSql "SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name LIKE 'ml\_%'") -ne '0') {
    throw 'PlanChecks requires the new, empty, disposable server.'
}
$dbRoot = "$PSScriptRoot\..\database"
$files = @(foreach ($folder in 'schema','seed','demo','migration') {
    Get-ChildItem -LiteralPath (Join-Path $dbRoot $folder) -Filter '*.sql'
})
$files = @($files | Sort-Object Name)
if ($files.Count -ne 52 -or $files[51].Name -ne '52_manual_stock_request.sql') { throw 'Recheck SQL sequence' }
for ($i = 1; $i -le 51; $i++) {
    $file = $files[$i-1]
    if (!$file.Name.StartsWith(('{0:00}_' -f $i))) { throw "Unexpected script $i" }
    Invoke-PlanSql (Get-Content -LiteralPath $file.FullName -Raw -Encoding utf8) | Out-Null
}
& "$PSScriptRoot\..\database\migrate.ps1" -Mode Preflight -Port 33759
$gate = Get-Content -Raw -Encoding utf8 -LiteralPath "$PSScriptRoot\..\database\verify\preflight-52.sql"
$before = Invoke-PlanSql $gate
if ($before -notmatch '^1\t0\t0\t0\t(\d+)$') { throw "Review synthetic v51 preflight counts: $before" }
$expected = [int]$Matches[1]
Invoke-PlanSql (Get-Content -LiteralPath $files[51].FullName -Raw -Encoding utf8) | Out-Null
$after = Invoke-PlanSql $gate
if ($after -notmatch '^0\t1\t' -or (Invoke-PlanSql 'SELECT COUNT(*) FROM ml_inventory.manual_stock_request WHERE request_hash IS NULL') -ne "$expected") {
    throw 'The v51 gate must reject v52. Legacy ledger count must match.'
}
# PlanChecks starts the application afterwards, so apply the V53 compatibility/data step too.
Invoke-PlanSql (Get-Content -LiteralPath "$PSScriptRoot\..\database\repair\53_data_reconciliation.sql" -Raw -Encoding utf8) | Out-Null
[ordered]@{ target='isolated 33759'; preflight='PASS'; v51Gate=$before; v52Reentry=$after; legacyKeys=$expected } |
    ConvertTo-Json | Set-Content -LiteralPath "$w\plan-gate.json" -Encoding utf8
Write-Output "PASS v51 preflight, expected legacy keys $expected, v52 re-entry detected"
