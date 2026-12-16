# ============================================================
# 停止内网穿透：关掉本脚本启动的 cloudflared 与统一入口页
# 用法：powershell -ExecutionPolicy Bypass -File tunnel\stop-tunnel.ps1
# ============================================================
param([switch]$Quiet)

$ErrorActionPreference = 'SilentlyContinue'
$tunnelDir = $PSScriptRoot
$pidsFile = Join-Path $tunnelDir 'pids.json'
$urlsFile = Join-Path $tunnelDir 'urls.json'
$publicFile = Join-Path $tunnelDir 'public-url.txt'

$killed = @()

# 1) 按记录 PID 关
if (Test-Path $pidsFile) {
    try {
        $map = Get-Content $pidsFile -Raw | ConvertFrom-Json
        foreach ($prop in $map.PSObject.Properties) {
            $p = Get-Process -Id $prop.Value -ErrorAction SilentlyContinue
            if ($p) { Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue; $killed += $p.Id }
        }
    } catch { }
}
# 2) 兜底：关掉所有从本目录 bin 启动的 cloudflared
$cf = Get-CimInstance Win32_Process -Filter "Name='cloudflared.exe'" -ErrorAction SilentlyContinue
foreach ($proc in $cf) {
    if ($proc.CommandLine -and $proc.CommandLine -like "*$tunnelDir*") {
        Stop-Process -Id $proc.ProcessId -Force -ErrorAction SilentlyContinue
        $killed += $proc.ProcessId
    }
}
# 3) 兜底：关掉 serve.js 入口页
$nodes = Get-CimInstance Win32_Process -Filter "Name='node.exe'" -ErrorAction SilentlyContinue
foreach ($proc in $nodes) {
    if ($proc.CommandLine -and $proc.CommandLine -like "*serve.js*" -and $proc.CommandLine -like "*$tunnelDir*") {
        Stop-Process -Id $proc.ProcessId -Force -ErrorAction SilentlyContinue
        $killed += $proc.ProcessId
    }
}

# 4) 清掉地址文件，入口页会显示「隧道未启动」
'{"updatedAt":null,"apps":{},"entry":null}' | Set-Content -Path $urlsFile -Encoding UTF8
Remove-Item $publicFile -ErrorAction SilentlyContinue
Remove-Item $pidsFile -ErrorAction SilentlyContinue

if (-not $Quiet) {
    $uniq = ($killed | Sort-Object -Unique)
    if ($uniq.Count -gt 0) {
        Write-Host ("已停止隧道进程: " + ($uniq -join ', ')) -ForegroundColor Green
    } else {
        Write-Host '没有发现正在运行的隧道进程。' -ForegroundColor DarkGray
    }
    Write-Host '本地后端与前端仍在运行；要全部停止请用 stop-local.ps1' -ForegroundColor DarkGray
}
