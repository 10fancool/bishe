# 公网演示（免费内网穿透）

把本机的「明亮视光」整套系统临时发布到公网，方便评审、答辩、给同学/老师远程看一眼。

- 方案：**Cloudflare Quick Tunnel**（`cloudflared`），完全免费，**不用注册账号、不用买域名、不用公网 IP、不用改路由器**
- 只开 **1 条隧道**，一个 `https://xxx.trycloudflare.com` 链接打开三端
- 三端是 **Vite 生产构建**（`dist-public/`），比 dev server 走隧道快得多，也不会因为 HMR 卡住

## 一、怎么用

```powershell
# 1) 启动整套后端 + 建立隧道（会自动构建三端前端，首次约 1~3 分钟）
powershell -ExecutionPolicy Bypass -File tunnel\start-tunnel.ps1

# 2) 前端没改、只想换个隧道地址时，跳过构建（快，约 10 秒）
powershell -ExecutionPolicy Bypass -File tunnel\start-tunnel.ps1 -SkipBuild

# 3) 停掉隧道（本地后端/前端不动）
powershell -ExecutionPolicy Bypass -File tunnel\stop-tunnel.ps1
```

脚本跑完会打印一个链接，形如：

```
============== 把这个链接发给别人就行 ==============
  https://ambient-delivery-shadows-gif.trycloudflare.com
====================================================
```

这个链接同时写进 `tunnel\public-url.txt`，方便复制。

## 二、链接里有什么

| 路径 | 内容 | 演示账号（密码统一 `123456`） |
|---|---|---|
| `/` | 演示入口页（三端卡片） | — |
| `/customer/` | 顾客端 | `customer01`，或手机号 `13800138001` |
| `/console/` | 店铺端 | `manager01` / `opto01` / `sales01` |
| `/admin/` | 管理端 | `admin` / `hq01` |
| `/api/...` | 反向代理到网关 `127.0.0.1:8080` | — |

三端同源，所以浏览器里的登录态按 scope 分开存（`ml.customer.token` / `ml.console.token` / `ml.admin.token`），
可以在同一个浏览器里分别登录三个角色来回切换演示，互不覆盖；也不存在跨域问题。

## 三、它是怎么跑起来的

```
浏览器  ──https──>  Cloudflare 边缘  ──隧道──>  cloudflared.exe
                                                    │
                                                    ▼
                                        本机 5190  tunnel/serve.js
                                        ├ /            -> tunnel/index.html
                                        ├ /customer/   -> frontend-v2/apps/customer/dist-public
                                        ├ /console/    -> frontend-v2/apps/console/dist-public
                                        ├ /admin/      -> frontend-v2/apps/admin/dist-public
                                        └ /api/*       -> 127.0.0.1:8080 (ml-gateway)
```

前端构建时用 `--base=/customer/` 这类前缀，所以三个 SPA 能挂在同一个域名的不同路径下；
`apps/*/src/router/index.js` 用的是 `createWebHistory(import.meta.env.BASE_URL)`，
本地 `npm run dev`（base 为 `/`）行为完全不变。

## 四、必须知道的限制

1. **链接是临时的**：每次重启脚本都会分配新域名，旧链接立刻失效。要固定域名只有两条路——
   注册 Cloudflare 账号 + 自己的域名做 named tunnel，或者换 frp（要有一台公网服务器）。
2. **电脑不能睡**：休眠、关机、断网、关掉 `cloudflared` 进程，链接就挂了。
   答辩前把「电源和睡眠」设成「从不」。
3. **首次打开慢是正常的**：新域名 DNS 生效要 10~40 秒；部分网络（校园网/公司网）对 `trycloudflare.com`
   有额外限制，打不开时让访问方换手机 4G/5G 试试。
4. **Cloudflare 会限流**：同一台机器短时间内反复重开隧道，会返回 `429 Tunnelstore request failed`。
   脚本会自动退避重试（20s → 40s → …），如果连续失败，等 5~10 分钟再跑。
5. **这是演示环境，不是生产**：`ml.jwt.secret`、`ml.internal-token` 还是仓库默认值，
   所以**不要**把真实姓名、手机号、证件照、支付信息传上去；演示完就 `stop-tunnel.ps1`。

## 五、出问题先看这些

| 现象 | 排查 |
|---|---|
| 入口页打不开 / 502 | `tunnel\logs\tunnel.log.err` 看隧道状态；`tunnel\logs\serve.err` 看入口服务 |
| 入口页能开，但某端 404 | 该端没构建：重跑 `start-tunnel.ps1`（不带 `-SkipBuild`），看 `logs\build-*.log` |
| 页面能开、接口报 502 | 网关没起：`Get-NetTCPConnection -LocalPort 8080 -State Listen`；不行就跑 `start-local.ps1` |
| 登录后白屏 | 强刷（Ctrl+F5）清掉旧版缓存；确认访问的是 `/customer/` 而不是 `/customer` |
| 提示 429 | 等 5~10 分钟再跑脚本 |

## 六、本目录文件

| 文件 | 作用 |
|---|---|
| `start-tunnel.ps1` | 一键：检查后端 → 构建三端 → 起入口服务 → 建隧道 → 自检 → 打印链接 |
| `stop-tunnel.ps1` | 关掉隧道和入口服务，清掉地址文件 |
| `serve.js` | 5190 统一入口：静态托管三端 + `/api` 反代网关 |
| `index.html` | 演示入口页（三端卡片、账号提示） |
| `verify.js` | 用本机 Playwright 打开三端做冒烟检查：`node tunnel\verify.js https://你的域名` |
| `bin/cloudflared.exe` | Cloudflare 官方隧道客户端（首次运行自动下载，已 gitignore） |
| `logs/` | 隧道 / 入口服务 / 构建日志（已 gitignore） |
| `public-url.txt` | 当前对外链接（已 gitignore） |
