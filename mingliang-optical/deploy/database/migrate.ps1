[CmdletBinding()]
param(
    [ValidateSet('Preflight','Upgrade','Verify','Reconcile','Repair','InitDemo')]
    [string]$Mode = 'Verify',
    [ValidateRange(1,65535)][int]$Port = 3306,
    [string]$User = 'root',
    [string]$BackupDir = (Join-Path $env:LOCALAPPDATA 'Mingliang\backups')
)
$ErrorActionPreference = 'Stop'
$OutputEncoding = [System.Text.UTF8Encoding]::new($false)
if (-not $env:MYSQL_PWD) { throw 'Set MYSQL_PWD for this session first.' }
$databases = @('ml_user','ml_inventory','ml_store','ml_trade','ml_agent')
$schemas = "'" + ($databases -join "','") + "'"
$options = @('--no-defaults','--protocol=tcp','-h127.0.0.1',"--port=$Port","-u$User",
    '--default-character-set=utf8mb4')
$migrationDir = Join-Path $PSScriptRoot 'migration'
$verifyDir = Join-Path $PSScriptRoot 'verify'

function Invoke-LocalQuery([string]$Statement) {
    $result = $Statement | mysql.exe @options --connect-timeout=5 --batch --raw --skip-column-names
    if ($LASTEXITCODE) { throw "MySQL error $LASTEXITCODE. Review the statement and backup before retrying." }
    return $result
}
function Invoke-DatabaseFile([string]$Path) {
    Invoke-LocalQuery (Get-Content -LiteralPath $Path -Raw -Encoding utf8)
}
function Get-IntegrityQuery {
    # Compute the same digest using only pre-upgrade columns on both sides.
    $tables = Invoke-LocalQuery @"
SET SESSION group_concat_max_len=65536;
SELECT table_schema,table_name,
       GROUP_CONCAT(CONCAT(CHAR(96),column_name,CHAR(96)) ORDER BY ordinal_position SEPARATOR ',')
FROM information_schema.columns WHERE table_schema IN ($schemas)
GROUP BY table_schema,table_name ORDER BY table_schema,table_name;
"@
    $queries = foreach ($line in $tables) {
        $schema, $table, $cols = $line -split "`t"
        if ($schema -notmatch '^\w+$' -or $table -notmatch '^\w+$') { throw 'Unexpected table identifier' }
        # New migration rows are expected. Keep every version that existed before the upgrade in the digest.
        $filter = if ($schema -eq 'ml_trade' -and $table -eq 'schema_migration') {
            if ($installed.Count) { " WHERE version_no IN ($([int[]]$installed -join ','))" } else { " WHERE 1=0" }
        } else { '' }
        "SELECT '$schema.$table',COUNT(*),SHA2(COALESCE(GROUP_CONCAT(h ORDER BY h SEPARATOR ''),''),256) FROM (SELECT SHA2(JSON_ARRAY($cols),256) h FROM $schema.$table$filter) t"
    }
    return "SET SESSION group_concat_max_len=67108864; START TRANSACTION READ ONLY; " +
        ($queries -join " UNION ALL`n") + "; COMMIT;"
}
function Get-BusinessFingerprint([string]$Query) {
    $rows = Invoke-LocalQuery $Query
    foreach ($row in $rows) {
        $name, $count, $hash = $row -split "`t"
        if ([long]$count -gt 1048576 -or $hash -notmatch '^[a-f0-9]{64}$') {
            throw "Use a streaming checksum for $name before upgrading"
        }
    }
    return $rows
}
function Save-LocalBackup([string]$Prefix = 'pre-upgrade') {
    New-Item -ItemType Directory -Force -Path $BackupDir | Out-Null
    $path = Join-Path $BackupDir ("$Prefix-" + (Get-Date -Format 'yyyyMMdd-HHmmss-fff') + ".sql")
    if (Test-Path -LiteralPath $path) { throw "Backup already exists at $path" }
    mysqldump.exe @options --single-transaction --skip-lock-tables --no-tablespaces --set-gtid-purged=OFF `
        --hex-blob --triggers --routines --events "--result-file=$path" --databases @databases
    if ($LASTEXITCODE -or (Get-Item -LiteralPath $path).Length -eq 0) { throw 'Backup failed. No upgrades applied.' }
    Write-Host "Backup $path SHA256 $((Get-FileHash -LiteralPath $path).Hash)"
    return $path
}

if ((Invoke-LocalQuery 'SELECT @@port') -ne "$Port") { throw 'Unexpected database port' }
$existing = [int](Invoke-LocalQuery "SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name IN ($schemas)")
if ($Mode -eq 'InitDemo') {
    if ($existing -ne 0) { throw 'Demo initialization requires all five application databases to be absent.' }
    $initFiles = foreach ($folder in 'schema','seed','demo','migration','repair') {
        Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot $folder) -Filter '*.sql'
    }
    foreach ($scriptFile in $initFiles | Sort-Object Name) {
        Write-Host "Initializing $($scriptFile.Name)"
        Invoke-DatabaseFile $scriptFile.FullName | Out-Null
    }
} else {
    if ($existing -ne 5) { throw 'Expected all five existing application databases.' }
    $issues = @(Invoke-DatabaseFile (Join-Path $verifyDir 'preflight.sql'))
    if ($issues.Count) { throw ("Preflight conflicts: " + ($issues -join ', ')) }
    $null = Invoke-LocalQuery 'SELECT 1 FROM ml_trade.order_refund,ml_user.sys_user_session,ml_store.rx_share_grant LIMIT 0'
    if ($Mode -eq 'Preflight') { Write-Output 'Preflight passed.'; return }
    if ($Mode -eq 'Upgrade') {
        $installed = @()
        if ((Invoke-LocalQuery "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='ml_trade' AND table_name='schema_migration'") -eq '1') {
            $installed = @(Invoke-LocalQuery 'SELECT version_no FROM ml_trade.schema_migration')
        }
        # Keep an explicit allowlist. Never run historical seed or reset scripts on existing data.
        $schemaSteps = @(
            @{ name = '50_order_consistency.sql'; path = Join-Path $migrationDir '50_order_consistency.sql' },
            @{ name = '51_constraints_and_indexes.sql'; path = Join-Path $migrationDir '51_constraints_and_indexes.sql' },
            @{ name = '52_manual_stock_request.sql'; path = Join-Path $migrationDir '52_manual_stock_request.sql' }
        )
        $repairSteps = @(
            @{ name = '53_data_reconciliation.sql'; path = Join-Path $PSScriptRoot 'repair\53_data_reconciliation.sql' }
        )
        $pendingSchema = @($schemaSteps | Where-Object { ($_.name -split '_')[0] -notin $installed })
        $pendingRepair = @($repairSteps | Where-Object { ($_.name -split '_')[0] -notin $installed })
        if ($pendingSchema.Count -or $pendingRepair.Count) {
            $query = Get-IntegrityQuery
            $old = Get-BusinessFingerprint $query
            $dump = Save-LocalBackup
            $old | Set-Content -LiteralPath "$dump.before.tsv" -Encoding utf8
            foreach ($step in $pendingSchema) {
                Write-Host "Applying $($step.name)"
                Invoke-DatabaseFile $step.path | Out-Null
            }
            $new = Get-BusinessFingerprint $query
            $new | Set-Content -LiteralPath "$dump.after.tsv" -Encoding utf8
            if (Compare-Object $old $new) { throw 'Original data changed. Stop writes and inspect the two checksum files.' }
            if ($pendingSchema.Count) {
                Write-Host "All $($old.Count) original tables matched, including all original fields."
            }
            foreach ($step in $pendingRepair) {
                Write-Host "Applying $($step.name)"
                Invoke-DatabaseFile $step.path | Out-Null
            }
        } else {
            Write-Host 'No pending migrations.'
        }
    }
    if ($Mode -eq 'Repair') {
        $installed = @()
        if ((Invoke-LocalQuery "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='ml_trade' AND table_name='schema_migration'") -eq '1') {
            $installed = @(Invoke-LocalQuery 'SELECT version_no FROM ml_trade.schema_migration')
        }
        if ('53' -notin $installed) {
            $null = Save-LocalBackup 'pre-repair'
            Write-Host 'Applying 53_data_reconciliation.sql'
            Invoke-DatabaseFile (Join-Path $PSScriptRoot 'repair\53_data_reconciliation.sql') | Out-Null
        } else {
            Write-Host 'No pending repair.'
        }
    }
}
Invoke-DatabaseFile (Join-Path $verifyDir 'verify.sql')
if ($Mode -eq 'Reconcile') {
    Invoke-DatabaseFile (Join-Path $verifyDir 'reconcile.sql')
}
