# 第三阶段交接 · 第二阶段前端验收

2026-12-15，项目根目录 `mingliang-optical`，代码在当前工作区 `codex/backend-database-phase1`，未提交。下一次先读本页和 [接口变化](api-changes.md)，按源码定位。后续目标以用户新指令为准。

## 已完成

- `frontend-v2/packages/api/src/index.js` 统一 HTTP 和业务错误。每个应用复用进行中的刷新，迟到的 401 用已更新的令牌，最多重放一次。重放 409 或服务暂不可用保留登录，不自动重放 503。订单、代客订单、预约、调修按经办人和请求内容复用请求号。人工库存操作复用业务号，失败重试先查对应流水。安全上下文使用 sessionStorage 保存未确认请求的摘要和编号，同标签页刷新后可复用。无 Web Crypto 或存储不可写时仅在内存复用。
- `packages/shared/src/index.js` 和 `packages/ui/src/clock.js` 统一上海日期、处方可用性、支付时限、轮询和清理。切出标签页暂停查询，离开页面停止轮询。
- 顾客端 `Home / Booking` 传递并恢复门店和日期，显示已过点、约满、无排班、其他日期和网络错误。`Report / Checkout / Orders / OrderDetail` 保留更正前的历史记录，支持补绑有效处方，按实际截止时间倒计时。已受理支付、退款只核对进度，售后获批后以订单 REFUNDED 为完成依据。
- 工作台 `Appointments / Optometry / Review / DelegatedOrder / Orders / Lab / Inventory` 限制当日签到、岗位操作及本人订单审核。更正新增版本，保留原记录。加工默认显示 PROCESSING，可切换到已完成、已取消历史，售后时暂停推进。店长和总部看库存汇总，销售岗按权限沿用本店明细统计。历史待核对量计入锁定量。
- 管理端 `Home / Report` 统一日期范围、实付、抵扣和自然日日均。状态分布按创建日，营收按支付日。保留今日和近 7 日的固定门店对比。运营和平台首页都有补偿任务入口，分页读取，只有 MANUAL 能确认重排。重排成功仍需核对订单。

## 验收与复跑

本次使用 Node 24、PowerShell 7、Chrome 和现有 playwright-core。以下命令从项目根目录执行。esbuild 在本机默认临时目录曾出现删除临时文件被拒绝，构建时临时切换目录，启动隔离 MySQL 前恢复系统临时目录。

```powershell
Push-Location frontend-v2
$oldTemp = $env:TEMP
$oldTmp = $env:TMP
try {
    npm test
    if ($LASTEXITCODE) { throw 'Frontend tests failed' }
    $env:TEMP = (New-Item -ItemType Directory -Force .tmp-esbuild).FullName
    $env:TMP = $env:TEMP
    npm run build
    if ($LASTEXITCODE) { throw 'Build failed' }
} finally {
    $env:TEMP = $oldTemp
    $env:TMP = $oldTmp
    Pop-Location
}
$env:NODE_PATH = (Resolve-Path ../.tools/browser/node_modules).Path
pwsh -NoProfile -File deploy/verify/run-phase1.ps1 -Frontend
```

- `npm test` 通过 10 项。包括并发刷新、409、两种 503、退出竞态、请求号、库存流水、重复点击、上海跨日、处方、支付截止和报表自然日。
- `npm run build` 按 customer、console、admin 顺序构建通过。Vite 提示部分压缩后的 JS 分块超过 500 kB，三个入口和管理端图表可后续按需拆包。
- 隔离回归依赖已打包的后端 JAR、MySQL 服务端和客户端、Java 17，以及空闲的 33759、18100–18105 端口。`-Frontend` 在原有回归后运行 `deploy/verify/phase2.mjs`，不带参数仍仅走原回归。校验临时数据目录和端口后使用独立测试账号与订单。成功后停止六个服务和临时 MySQL，清理临时目录。
- 接口与浏览器联合验证通过。覆盖预约、异日签到拒绝、当日签到、验光复核及更正、下单、审核、支付、加工、质检返工、取镜、退货、补偿重试、本人和其他顾客、本店、跨店、总部。签到测试仅调整隔离预约日期。复核、审核、部分工序、取镜和退货通过接口驱动。
- Chrome 使用三端 dist、390×844 视口和洛杉矶时区。覆盖无号、断网、刷新恢复、结算、支付、加工操作和最终退款显示。受测路由无整页横向溢出和未捕获脚本异常。浏览器模拟已受理 503 及人工任务确认，验证不重复支付、离开页面停止轮询、确认框展示订单号和任务信息。真实补偿失败和重排由隔离接口回归覆盖。

## 已知边界

1. 未修改后端业务代码，未初始化或修补本机业务库，未录入正式排班。第一阶段记录的 52 笔待审核订单、7 件历史锁定、2 笔加工差异、3 个旧号源差异未重新核对。继续使用隔离数据，正式排班按实际营业安排录入。
2. 当前订单明细行缺少商品品类。定制订单、失效或已更正处方会在支付前拦截。未绑处方的历史 STOCK 单可先补绑，是否含镜片由后端支付校验，收到要求绑定的 409 后提示补绑。后续可由订单详情提供 requiresPrescription。历史订单缺少 payDeadline 时后端拒绝支付，前端提示联系门店。
3. 库存人工操作的 bizNo 是流水查询依据。前端查流水能减少超时重试风险，跨设备并发仍需后端唯一性约束保障。锁定历史量仅汇总接口可见，单行明细未返回 legacyLocked。
4. 未做正式部署、真实支付或线上补偿操作。验收为本机 Chrome 和隔离服务，尚无其他浏览器或真机覆盖。
