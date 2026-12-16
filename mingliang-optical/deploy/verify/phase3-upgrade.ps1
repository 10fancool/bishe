# Exercise upgrade and restore only inside run-phase1's disposable MySQL, before services start.
param([switch]$ExistingCopy)
$ErrorActionPreference = 'Stop'
function Invoke-FixtureSql([string]$statement) {
    $result = $statement | mysql.exe @client --default-character-set=utf8mb4
    if ($LASTEXITCODE) { throw 'Temporary database check failed' }
    return $result
}
if (!$mysqlProcess -or $mysqlProcess.HasExited -or $w -ne (Join-Path $envRoot $sessionName) -or
    $sessionName -notmatch '^ml-phase1-[a-f0-9]{32}$' -or
    (Invoke-FixtureSql 'SELECT @@port') -ne '33759' -or
    (Invoke-FixtureSql 'SELECT @@datadir') -ne "$w\data\") { throw 'Unexpected migration test environment' }
$version = 'SELECT GROUP_CONCAT(version_no ORDER BY version_no) FROM ml_trade.schema_migration'
if (!$ExistingCopy) {
    if ((Invoke-FixtureSql $version) -ne '50,51,52,53') { throw 'New schema missing' }
    # Only reverse the additive fixture migrations in the just-created disposable instance.
    Invoke-FixtureSql 'DROP TABLE ml_inventory.manual_stock_request; DROP TABLE IF EXISTS ml_inventory.stock_reconciliation_issue; ALTER TABLE ml_trade.business_compensation DROP COLUMN biz_type; DELETE FROM ml_trade.schema_migration WHERE version_no IN (52,53);'
    Invoke-FixtureSql "INSERT INTO ml_inventory.stock_log(sku_id,store_id,biz_type,biz_no,change_qty) VALUES (890123456,1,'TRANSFER_OUT','phase3-prior',1),(890123456,2,'TRANSFER_IN','phase3-prior',1)"
}
if ((Invoke-FixtureSql $version) -ne '50,51' -or
    (Invoke-FixtureSql "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='ml_inventory' AND table_name='manual_stock_request'") -ne '0') {
    throw 'Expected an isolated version 51 snapshot'
}
$verifySql = Get-Content -LiteralPath "$PSScriptRoot\..\database\verify\verify.sql" -Raw -Encoding utf8
$prior = @(Invoke-FixtureSql $verifySql | Where-Object { $_ -notmatch '^(versions|future available slots)' })
$migration = "$PSScriptRoot\..\database\migrate.ps1"
$backupRoot = "$w\backups"
& $migration -Mode Upgrade -Port 33759 -BackupDir $backupRoot | Out-Null
$dump = Get-ChildItem -LiteralPath $backupRoot -Filter '*.sql' | Select-Object -First 1
if (!$dump -or (Invoke-FixtureSql $version) -ne '50,51,52,53') { throw 'Upgrade or backup failed' }
& $migration -Mode Upgrade -Port 33759 -BackupDir $backupRoot | Out-Null
Invoke-FixtureSql (Get-Content -LiteralPath "$PSScriptRoot\..\database\migration\52_manual_stock_request.sql" -Raw -Encoding utf8)
if (@(Get-ChildItem -LiteralPath $backupRoot -Filter '*.sql').Count -ne 1) { throw 'Repeated upgrade applied changes' }
Invoke-FixtureSql 'DROP TABLE ml_inventory.manual_stock_request; DROP TABLE IF EXISTS ml_inventory.stock_reconciliation_issue'
Get-Content -LiteralPath $dump.FullName -Raw -Encoding utf8 | mysql.exe @client --default-character-set=utf8mb4
if ($LASTEXITCODE -or (Invoke-FixtureSql $version) -ne '50,51') { throw 'Restore failed' }
& $migration -Mode Upgrade -Port 33759 -BackupDir $backupRoot | Out-Null
$digests = @(Get-ChildItem -LiteralPath $backupRoot -Filter '*.before.tsv')
if ($digests.Count -ne 2 -or (Compare-Object (Get-Content $digests[0].FullName) (Get-Content $digests[1].FullName))) {
    throw 'Restored original field digests differ'
}
$missingHistory = Invoke-FixtureSql "SELECT COUNT(*) FROM ml_inventory.stock_log l LEFT JOIN ml_inventory.manual_stock_request r ON r.biz_no=TRIM(l.biz_no) WHERE l.biz_type IN ('INBOUND','OUTBOUND','TRANSFER_IN','TRANSFER_OUT','STOCKTAKE') AND TRIM(l.biz_no)<>'' AND r.biz_no IS NULL"
if ($missingHistory -ne '0') { throw 'Historical manual business numbers were not protected' }
$after = @(Invoke-FixtureSql $verifySql | Where-Object { $_ -notmatch '^(versions|future available slots)' })
if ((Compare-Object $prior $after) -or (Invoke-FixtureSql $version) -ne '50,51,52,53') { throw 'Reconciliation changed' }
Write-Output "PASS isolated migration 51 to 53, repeat, restore and re-upgrade with $((Get-Content $digests[0].FullName).Count) table digests"
