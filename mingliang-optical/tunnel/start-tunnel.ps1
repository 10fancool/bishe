# ============================================================
# 免费内网穿透（Cloudflare Quick Tunnel）—— 一个公网链接打开整套系统
#
#   · 免费、不用注册账号、不用域名、不用公网 IP、不用改路由器
#   · 只开 1 条隧道：本机 5190「统一入口」-> https://xxxx.trycloudflare.com
#        /            演示入口页（三端卡片）
#        /customer/   顾客端
#        /console/    店铺端
#        /admin/      管理端
#        /api/...     网关反向代理（同源，绕开 CORS）
#   · 三端是 Vite 生产构建（base = /customer/ 等），比 dev server 经隧道快很多
#
# 用法：
#   powershell -ExecutionPolicy Bypass -File tunnel\start-tunnel.ps1
#   powershell -ExecutionPolicy Bypass -File tunnel\start-tunnel.ps1 -SkipBuild   # 前端没改，跳过构建
#   powershell -ExecutionPolicy Bypass -File tunnel\start-tunnel.ps1 -Restart     # 先停再起
# 停止：
#   powershell -ExecutionPolicy Bypass -File tunnel\stop-tunnel.ps1
# ============================================================
param(
    [switch]$SkipBuild,
    [switch]$Restart,
    [int]$Port = 5190
)

$ErrorActionPreference = 'Stop'
$tunnelDir = $PSScriptRoot
$projRoot = Split-Path -Parent $tunnelDir
$feRoot = Join-Path $projRoot 'frontend-v2'
$binDir = Join-Path $tunnelDir 'bin'
$logDir = Join-Path $tunnelDir 'logs'
$cfExe = Join-Path $binDir 'cloudflared.exe'
$urlsFile = Join-Path $tunnelDir 'urls.json'
$pidsFile = Join-Path $tunnelDir 'pids.json'
$publicFile = Join-Path $tunnelDir 'public-url.txt'

New-Item -ItemType Directory -Force $logDir, $binDir | Out-Null

function Write-Step($t) { Write-Host $t -ForegroundColor Cyan }
function Write-Ok($t) { Write-Host $t -ForegroundColor Green }
function Write-Warn2($t) { Write-Host $t -ForegroundColor Yellow }
function Write-Bad($t) { Write-Host $t -ForegroundColor Red }
function Test-Port([int]$p) { return [bool](Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue) }

# ---------------- 1. cloudflared ----------------
if (-not (Test-Path $cfExe)) {
    Write-Step '未找到 cloudflared.exe，从 Cloudflare 官方 GitHub 下载（约 55MB，只下一次）...'
    $dl = 'https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-windows-amd64.exe'
    try {
        $ProgressPreference = 'SilentlyContinue'
        Invoke-WebRequest -Uri $dl -OutFile $cfExe -UseBasicParsing -TimeoutSec 600
        Write-Ok "下载完成: $cfExe"
    } catch {
        Write-Bad "下载失败：$($_.Exception.Message)"
        Write-Warn2 "请手动下载后放到 $cfExe"
        Write-Warn2 "  $dl"
        exit 1
    }
}

if ($Restart) {
    Write-Step '先停掉已有隧道 ...'
    & powershell -ExecutionPolicy Bypass -File (Join-Path $tunnelDir 'stop-tunnel.ps1') -Quiet
    Start-Sleep -Seconds 2
}

# ---------------- 2. 后端网关 ----------------
if (-not (Test-Port 8080)) {
    Write-Warn2 '网关 8080 未监听，正在调用 start-local.ps1 启动后端（首次约 1~3 分钟）...'
    & powershell -ExecutionPolicy Bypass -File (Join-Path $projRoot 'start-local.ps1')
    Start-Sleep -Seconds 3
}
if (-not (Test-Port 8080)) {
    Write-Bad '网关 8080 仍然没起来，先手工确认后端能跑：powershell -File start-local.ps1'
    exit 1
}
Write-Host '网关 8080 已就绪' -ForegroundColor DarkGray

# ---------------- 3. 前端生产构建（带 base 前缀） ----------------
if (-not $SkipBuild) {
    $vite = Join-Path $feRoot 'node_modules\vite\bin\vite.js'
    if (-not (Test-Path $vite)) {
        Write-Bad "找不到 vite（$vite），请先在 frontend-v2 执行 npm install"
        exit 1
    }
    $jobs = @(
        @{ name = '顾客端'; dir = 'customer'; base = '/customer/' },
        @{ name = '店铺端'; dir = 'console';  base = '/console/' },
        @{ name = '管理端'; dir = 'admin';    base = '/admin/' }
    )
    # esbuild 在系统 %TEMP% 下偶尔删不动临时文件（Access is denied），
    # 统一把临时目录指到项目内，构建更稳。
    $env:TEMP = (Join-Path $feRoot '.tmp-build')
    $env:TMP = $env:TEMP
    $env:ESBUILD_TMPDIR = $env:TEMP
    New-Item -ItemType Directory -Force $env:TEMP | Out-Null

    foreach ($j in $jobs) {
        Write-Step "构建 $($j.name)（base=$($j.base) -> dist-public）..."
        $appDir = Join-Path $feRoot "apps\$($j.dir)"
        $buildLog = Join-Path $logDir "build-$($j.dir).log"
        $cmd = "cd /d `"$appDir`" && node `"$vite`" build --base=$($j.base) --outDir dist-public --emptyOutDir > `"$buildLog`" 2>&1"
        cmd /c $cmd | Out-Null
        if ($LASTEXITCODE -ne 0) {
            Write-Bad "  $($j.name) 构建失败，日志：$buildLog"
            Get-Content $buildLog -Tail 15 -ErrorAction SilentlyContinue | ForEach-Object { Write-Host "    $_" -ForegroundColor DarkGray }
            exit 1
        }
        if (-not (Test-Path (Join-Path $appDir 'dist-public\index.html'))) {
            Write-Bad "  $($j.name) 构建产物缺少 index.html"
            exit 1
        }
        Write-Ok "  $($j.name) 构建完成"
    }
} else {
    Write-Host '已指定 -SkipBuild，跳过前端构建' -ForegroundColor DarkGray
}

# ---------------- 4. 统一入口服务（本地 5190） ----------------
if (Test-Port $Port) {
    Write-Host "本地 $Port 已在监听，复用现有入口服务" -ForegroundColor DarkGray
} else {
    Write-Step "启动统一入口服务 localhost:$Port ..."
    $serveJs = Join-Path $tunnelDir 'serve.js'
    $env:PORT = "$Port"
    Start-Process -FilePath 'node.exe' -ArgumentList @("`"$serveJs`"") `
        -WorkingDirectory $tunnelDir `
        -RedirectStandardOutput (Join-Path $logDir 'serve.out') `
        -RedirectStandardError (Join-Path $logDir 'serve.err') -WindowStyle Hidden | Out-Null
    Remove-Item Env:\PORT -ErrorAction SilentlyContinue
    for ($i = 0; $i -lt 30; $i++) {
        if (Test-Port $Port) { break }
        Start-Sleep -Milliseconds 300
    }
    if (-not (Test-Port $Port)) {
        Write-Bad "统一入口启动失败，看 tunnel\logs\serve.err"
        exit 1
    }
    Write-Ok "统一入口已就绪"
}

# ---------------- 5. 建隧道（429 限流就退避重试） ----------------
function Start-TunnelOnce([int]$localPort) {
    $log = Join-Path $logDir 'tunnel.log'
    Remove-Item $log, "$log.err" -ErrorAction SilentlyContinue
    $cfArgs = @('tunnel', '--no-autoupdate', '--url', "http://localhost:$localPort",
                '--http-host-header', "localhost:$localPort")
    $p = Start-Process -FilePath $cfExe -ArgumentList $cfArgs `
        -RedirectStandardOutput $log -RedirectStandardError "$log.err" `
        -PassThru -WindowStyle Hidden
    return @{ proc = $p; files = @($log, "$log.err") }
}

function Get-TunnelUrlOrReason($t, [int]$timeoutSec) {
    $deadline = (Get-Date).AddSeconds($timeoutSec)
    while ((Get-Date) -lt $deadline) {
        foreach ($f in $t.files) {
            if (Test-Path $f) {
                $m = Select-String -Path $f -Pattern 'https://[a-z0-9-]+\.trycloudflare\.com' -AllMatches -ErrorAction SilentlyContinue | Select-Object -First 1
                if ($m) { return @{ url = $m.Matches[0].Value; reason = $null } }
                $limited = Select-String -Path $f -Pattern 'status 429|Tunnelstore request failed' -ErrorAction SilentlyContinue | Select-Object -First 1
                if ($limited) { return @{ url = $null; reason = '429' } }
            }
        }
        if ($t.proc.HasExited) { return @{ url = $null; reason = 'exit' } }
        Start-Sleep -Milliseconds 500
    }
    return @{ url = $null; reason = 'timeout' }
}

$url = $null
$backoff = 20
for ($attempt = 1; $attempt -le 5; $attempt++) {
    Write-Step "申请 Cloudflare 临时隧道（第 $attempt 次）..."
    $tun = Start-TunnelOnce $Port
    $r = Get-TunnelUrlOrReason $tun 45
    if ($r.url) {
        $url = $r.url
        $cfPid = $tun.proc.Id
        break
    }
    if (-not $tun.proc.HasExited) { Stop-Process -Id $tun.proc.Id -Force -ErrorAction SilentlyContinue }
    if ($r.reason -eq '429') {
        Write-Warn2 "  Cloudflare 免费隧道限流（429），等 $backoff 秒再试 ..."
        Start-Sleep -Seconds $backoff
        $backoff = [Math]::Min($backoff * 2, 90)
        continue
    }
    Write-Warn2 "  没拿到地址（$($r.reason)），重试 ..."
    Start-Sleep -Seconds 5
}

if (-not $url) {
    Write-Bad '隧道建立失败。'
    Write-Bad '常见原因：同机短时间内申请太多次被 Cloudflare 限流，等 5~10 分钟再跑一次本脚本。'
    Write-Bad "日志：$logDir\tunnel.log.err"
    exit 1
}
Write-Ok "隧道地址: $url"

# ---------------- 6. 记录地址 ----------------
$payload = [ordered]@{
    updatedAt = (Get-Date).ToString('yyyy-MM-dd HH:mm:ss')
    entry     = $url
    apps      = [ordered]@{ customer = "$url/customer/"; console = "$url/console/"; admin = "$url/admin/" }
}
($payload | ConvertTo-Json -Depth 5) | Set-Content -Path $urlsFile -Encoding UTF8
(@{ entry = $cfPid; serve = (Get-NetTCPConnection -LocalPort $Port -State Listen | Select-Object -First 1).OwningProcess } | ConvertTo-Json) |
    Set-Content -Path $pidsFile -Encoding UTF8
$url | Set-Content -Path $publicFile -Encoding UTF8

# ---------------- 7. 公网自检 ----------------
Write-Host ''
Write-Step '公网自检（新域名要 10~40 秒 DNS 生效）...'
function Test-Public($label, $u, [switch]$Post) {
    for ($i = 0; $i -lt 15; $i++) {
        try {
            if ($Post) {
                $body = @{ username = 'customer01'; password = '123456' } | ConvertTo-Json
                $res = Invoke-WebRequest -Uri $u -Method Post -ContentType 'application/json' -Body $body -UseBasicParsing -TimeoutSec 20
            } else {
                $res = Invoke-WebRequest -Uri $u -UseBasicParsing -TimeoutSec 20
            }
            if ($res.StatusCode -ge 200 -and $res.StatusCode -lt 400) {
                Write-Ok "  $label`: OK ($($res.StatusCode))"
                return $true
            }
        } catch {
            Start-Sleep -Seconds 3
        }
    }
    Write-Warn2 "  $label`: 暂时不通（DNS 缓存或网络波动），稍后重试即可"
    return $false
}

Test-Public '入口页' "$url/" | Out-Null
Test-Public '顾客端' "$url/customer/" | Out-Null
Test-Public '店铺端' "$url/console/" | Out-Null
Test-Public '管理端' "$url/admin/" | Out-Null
Test-Public '登录接口' "$url/api/user/login" -Post | Out-Null

# ---------------- 8. 汇总 ----------------
Write-Host ''
Write-Host '============== 把这个链接发给别人就行 ==============' -ForegroundColor Green
Write-Host "  $url" -ForegroundColor Yellow
Write-Host '====================================================' -ForegroundColor Green
Write-Host ''
Write-Host '  顾客端  ' -NoNewline; Write-Host "$url/customer/"
Write-Host '  店铺端  ' -NoNewline; Write-Host "$url/console/"
Write-Host '  管理端  ' -NoNewline; Write-Host "$url/admin/"
Write-Host ''
Write-Host '  账号：customer01 / manager01 / admin，密码统一 123456' -ForegroundColor DarkGray
Write-Host "  地址也写到了 tunnel\public-url.txt" -ForegroundColor DarkGray
Write-Host '  停止穿透：powershell -ExecutionPolicy Bypass -File tunnel\stop-tunnel.ps1' -ForegroundColor DarkGray
Write-Host '  提醒：电脑休眠 / 关机 / 断开网络，链接立刻失效；重启脚本会换新域名。' -ForegroundColor DarkGray
