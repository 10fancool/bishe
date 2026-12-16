# 第三阶段开工单

2026-12-15 · 明亮眼镜 · 在内层仓库 `mingliang-optical` 执行

第二阶段交接没有指定第三阶段的固定范围。本单建议先处理订单和库存的遗留问题，再做 AI 联调、演示及部署检查。若 AI 专项已由其他对话完成，复用现有成果和测试，优先处理尚未通过的验收项。

## 可直接复制到新对话

> 开始执行第三阶段。先读本轮的 `.codex/phase3-start.md` 和 `.codex/phase3-acceptance.md`，需要第二阶段细节时再查 `.codex/phase3-handoff.md` 和 `.codex/api-changes.md`。跳过过期文档。先用 git status 和源码核对现状，保留未提交的前端和 AI 改动，已完成的项目只做验证。按验收编号依次完成订单处方判断、库存历史锁定和人工操作幂等、AI 助手与业务流程联调、三端回归、演示及部署检查。只用隔离数据测试，保留现有功能和数据。不要向业务库导入演示数据、改写历史差异、调用付费模型或发布到外部环境。补齐自动化测试，实际运行验证，交付分项结果、复跑步骤、演示流程和剩余风险。尽量省 Token，遇到重大问题再问我。

## 先做这两步

1. 在本机项目根目录运行 `git status -sb`。准备时分支是 `codex/backend-database-phase1`。第二阶段交接和部分实现只在工作区中，直接从 HEAD 创建新工作区可能缺少这些内容。先核对差异，避免覆盖并行修改。
2. 运行下面的只读预检。它检查构建工具、浏览器依赖、隔离端口和构建时间，不会读取密钥或连接数据库。发现旧 JAR 或 dist 时从当前源码构建。

```powershell
pwsh.exe -NoProfile -File deploy/verify/check-phase3.ps1
```

## 建议执行顺序

准备材料时，工作区已经出现 `OrderMain.requiresPrescription`、`Inventory.legacyLocked`、`52_manual_stock_request.sql` 以及 `deploy/verify/phase3.mjs`。这些是现在的核查入口。先检查实现与断言，避免重复创建表、字段或同名测试。迁移文件存在不代表业务库已经执行。

| 顺序 | 先看哪些源码 | 交付和验收 |
| --- | --- | --- |
| 1. 交易与库存 | `backend/ml-trade` 的 OrderDetailVO、OrderQueryService、OrderService、OrderMainMapper，`backend/ml-inventory` 的 Inventory、StockService、StockController，`frontend-v2/packages/api/src/index.js` | 先补接口测试，再串联顾客订单页和工作台。完成 T1 至 T4。 |
| 2. 智能助手 | `backend/ml-agent` 的 ChatRequest、ChatVO、AgentService、FallbackAgent、tool，顾客端 `AgentDrawer.vue`、`Booking.vue` | 先比对最新代码，复用正在实现的上下文和候选时段。完成 A1 至 A4。 |
| 3. 三端和演示 | `deploy/verify/phase1.mjs`、`phase2.mjs`、`frontend-v2/tests`、三端入口及路由 | 复用隔离测试账号和排班。先记录构建分块大小，再按需处理重型依赖。完成 E1 至 E3。 |
| 4. 交付 | `start-local.ps1`、`stop-local.ps1`、`deploy/docker-compose.yml`、`deploy/database` | 完成本机部署核对 D1、D2。附带实际结果与未覆盖项，完成下一轮交接。 |

## 复跑方式

下面两条命令按需要选一条。Full 包含 Build。已缓存 Maven 依赖时可用 `-Offline`，缺少缓存时按当前开发环境配置决定是否去掉这个参数。脚本不自动安装 npm 依赖。

```powershell
pwsh.exe -NoProfile -File deploy/verify/check-phase3.ps1 -Mode Build -Offline
pwsh.exe -NoProfile -File deploy/verify/check-phase3.ps1 -Mode Full -Offline
```

- **Build** 运行 Maven 测试和打包，再执行前端测试和三端构建。请先确认没有其他进程正在写同一份构建产物。
- **Full** 继续调用 `run-phase1.ps1 -Frontend`。使用独立 MySQL 33759、网关及服务 18100 至 18105 和本机 Chrome。遇到占用时保留原进程，换时间复跑。已有脚本将模型地址定向到本机不可用端口，并清空测试模型密钥。
- **通过条件** 包括新增的专项用例和完整回归。对照 [验收表](phase3-acceptance.md) 逐项填写。只看到构建成功或健康检查成功，不能将未执行的专项用例标为已通过。

## 准备时的实测基线

2026-12-15 09:56 的源码副本执行了 Full。为避开正在使用的端口，最后一轮仅在临时副本中改用 33859 和 18200 至 18205。验证使用已安装的前端依赖，未验证从空缓存离线安装。

| 检查 | 实测结果 |
| --- | --- |
| 测试和构建 | 后端 106 项、前端 10 项通过，三端构建成功。 |
| 隔离联调 | 01 至 52 空库初始化、六服务、交易和预约并发、补偿重试、Chrome 三端流程、AI 离线降级、会员隔离和预约二次确认通过。 |
| 前端体积 | 压缩传输前的构建文件中，顾客端入口约 1.14 MB、工作台入口 1.17 MB、管理端入口 1.18 MB、管理首页分块 1.05 MB。Vite 仍提示分块超过 500 kB。 |
| 待单独核对 | 逐项核对 T1 至 T4，特别是跨设备重试、不同请求内容复用同一业务号。副本建立后新增的 `deploy/verify/phase3-upgrade.ps1` 尚未计入本次结果，需在现有隔离入口复跑。真实模型、真机和正式发布未验证。 |

## 数据和交付边界

- 第一阶段应用了迁移 50、51。确需改表时，先确认下一可用版本号，同步更新迁移允许列表，验证空库初始化、旧库副本升级、重复执行和原字段摘要。阶段内先交付验证过的迁移文件。
- 2026-12-14 对账曾发现 52 笔待审核订单缺有效预占、7 件历史锁定、2 笔加工状态差异、3 个旧号源差异。以上是历史基线。以只读对账结果为准。正式排班需依据门店实际安排。
- 建议最终生成 `.codex/phase3-results.md`，记录版本、命令、验收编号、结果和遗留事项。记录中排除账号口令、令牌、密钥、个人处方及真实数据库备份。

[第二阶段交接](phase3-handoff.md) · [既有 API](api-changes.md) · [验收表与演示](phase3-acceptance.md)
