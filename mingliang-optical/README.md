# 明亮视光 · 连锁眼镜门店验光配镜管理系统

基于 Spring Cloud 的分布式视光门店管理平台，覆盖「预约 → 验光建档 → 处方复核 → 选品下单 → 支付 → 加工六工序 → 取镜」主链路。

> **当前阶段：优化整改、历史数据对账修复与本地验收已完成。** 三端前端（顾客 / 店铺 / 管理）统一在 `frontend-v2`，角色登录门禁、跨店处方、库存预警、真实商品图、审计链路、Knife4j、Sentinel 降级、经营图表与智能体运行统计均已落地。Agent 多轮对话与独立会话表按当前安排暂不实施。
> 最终结论见 [整改验收报告](docs/整改验收报告.md)，运行与账号信息见下文。

---

## 1. 系统概览

```
                         ┌──────────────┐
   顾客端 :5181 ─────────▶│              │
   店铺端 :5182 ─────────▶│  ml-gateway  │ :8080   JWT + 每请求实时授权 + 路由
   管理端 :5183 ─────────▶│              │
                         └──────┬───────┘
        ┌───────────┬───────────┼───────────┬───────────┐
        ▼           ▼           ▼           ▼           ▼
   ml-user     ml-store    ml-trade   ml-inventory   ml-agent
    :8081        :8082       :8083        :8084        :8085
   账号/RBAC    门店/预约    商品/订单    库存/流水      LLM 工具编排
   会员/积分    验光/质控    加工/取镜
   审计/授权    号源/提醒    优惠券/通知
        │           │           │           │           │
     ml_user     ml_store    ml_trade   ml_inventory   ml_agent      （一服务一 schema，同实例 MySQL）
```

| 服务 | 端口 | 职责 | schema |
|---|---|---|---|
| ml-gateway | 8080 | 统一入口、JWT 校验、剥离伪造身份头、每请求回调用户服务取实时授权 | — |
| ml-user | 8081 | 登录/注册、RBAC、菜单、会话撤销、临时授权、会员积分、审计、敏感访问审批 | ml_user |
| ml-store | 8082 | 门店、验光师、排班号源、预约、验光建档、处方质控、字段披露策略、复查提醒 | ml_store |
| ml-trade | 8083 | 商品 SPU/SKU、订单状态机、支付（模拟）、加工六工序、取镜核销、优惠券、通知、报表、调修 | ml_trade |
| ml-inventory | 8084 | 门店库存、锁定/确认/释放、流水、孤儿锁对账 | ml_inventory |
| ml-agent | 8085 | 9 个业务工具、多轮工具调用、规则兜底、轨迹落库 | ml_agent |

**技术栈**：JDK 17 · Spring Boot 3.2.5 · Spring Cloud 2023.0.1 · Spring Cloud Alibaba（Nacos Discovery、Sentinel）· OpenFeign · MyBatis-Plus · MySQL 8 · springdoc / Knife4j · Vue 3 + Vite + Element Plus + ECharts。
**未引入**（论文中不得声称）：Redis、RabbitMQ、Seata、XXL-Job、独立链路追踪平台、K8s。

---

## 2. 目录结构

```
mingliang-optical/
├── backend/                    7 个 Maven 模块
│   ├── ml-common/              统一返回体 R、异常、JWT、用户上下文、脱敏工具、traceId
│   ├── ml-gateway/             网关
│   ├── ml-user/ ml-store/ ml-trade/ ml-inventory/ ml-agent/
│   └── pom.xml                 父 POM（BOM 统一版本）
├── frontend-v2/                ✅ 唯一维护的前端源码（npm workspaces）
│   ├── apps/customer/          顾客端 :5181
│   ├── apps/console/           店铺端 :5182
│   ├── apps/admin/             管理端 :5183（一个端两个视角）
│   └── packages/{api,shared,ui,composables}
├── portal/                     统一入口页 :5180（指向 frontend-v2 三端）
├── deploy/
│   ├── docker-compose.yml      MySQL + Nacos + Redis + 六个后端 + 三端 Nginx 前端
│   ├── database/
│   │   ├── schema/             基础表结构（01~05）
│   │   ├── seed/               角色、菜单与基础种子数据
│   │   ├── demo/               演示账号与演示业务数据
│   │   ├── migration/          按编号执行的增量迁移（含 50~52）
│   │   ├── repair/             V53 历史数据对账与兼容字段修复
│   │   ├── verify/             预检、汇总校验与差异明细 SQL
│   │   └── docker-init.sh      Compose 首次初始化入口
│   ├── seed/demo.js            ✅ 演示主链路一键重建（可重复执行）
│   ├── seed/scenario.js        ✅ 补齐优惠券、低库存、待审批退款与最近 30 天经营数据
│   └── verify/                 接口/越权/并发/安全回归脚本
├── evidence/                   脚本结果 JSON + 答辩证据
├── docs/                       需求、权限、设计、审核与验收文档
├── thesis/                     论文/表格/设计文档等非代码材料
└── start-local.ps1 / stop-local.ps1
```

---

## 3. 快速开始（本机 MySQL，已验证）

### 3.1 环境

| 依赖 | 版本 | 说明 |
|---|---|---|
| JDK | 17 | 必须；脚本会自己找 `%USERPROFILE%\.jdks\temurin-17*` 或 `JAVA_HOME` |
| MySQL | 8.x | 默认 `127.0.0.1:3306`，root/root，可在各 `application-local.yml` 修改 |
| Node.js | 20+（推荐 24） | 前端与验证脚本；`start-local.ps1` 会检查主版本 |

### 3.2 初始化或升级数据库

```powershell
$env:MYSQL_PWD = 'root'   # 本机 MySQL 密码，按实际修改

# 空库初始化：要求五个业务库都不存在，依次执行 schema/seed/demo/migration/repair
pwsh -NoProfile -File deploy/database/migrate.ps1 -Mode InitDemo

# 已有 50/51 版本的数据库：校验原数据摘要后升级 50~52
pwsh -NoProfile -File deploy/database/migrate.ps1 -Mode Upgrade

# 历史数据对账与 V53 字段修复：备份、取消演示/测试遗留订单、释放孤儿锁并登记 V53
pwsh -NoProfile -File deploy/database/migrate.ps1 -Mode Repair

# 只读汇总对账 / 明细对账
pwsh -NoProfile -File deploy/database/migrate.ps1 -Mode Verify
pwsh -NoProfile -File deploy/database/migrate.ps1 -Mode Reconcile
```

> SQL 文件仍以原编号作为全局执行顺序，但按用途分目录管理：`schema`（01~05 基础结构）、`seed`（11/12/17/39/40 等菜单与权限种子）、`demo`（15/36/38/43 演示数据）、`migration`（其余增量迁移）、`repair`（53 历史数据修复）。`InitDemo` 和 `Upgrade` 不会把历史演示脚本跑到已有业务库上。
> 当前版本为 50~53：50 订单/库存一致性、51 约束与索引、52 人工库存业务号登记、53 历史数据对账与补偿字段 `biz_type`/对账记录表/预约来源。`start-local.ps1 -CheckOnly` 会检查 50~53。
> 数据库备份路径在 `%LOCALAPPDATA%\Mingliang\backups`（Upgrade）与 `...\reconcile-backups`（V53 对账），不进入 Git。

### 3.3 打包并启动

```powershell
cd backend
.\mvnw.cmd clean package
cd ..
powershell -ExecutionPolicy Bypass -File start-local.ps1
```

脚本会拉起 6 个后端服务、3 个前端 dev server 与统一入口页。停止：

```powershell
powershell -ExecutionPolicy Bypass -File stop-local.ps1
```

IDEA 已配置 JDK 17、Maven Wrapper 和本地 MySQL 数据源。运行下拉框选择 **“全栈一键启动（local）”**，可一次启动六个 Spring Boot 服务、三端 npm 前端和 5180 统一入口；共享配置位于 `.idea/runConfigurations/`。

### 3.4 重建演示数据

```powershell
node deploy/seed/demo.js      # 主链路（1 号店 / 中华城）：预约 → 验光 → 复核 → 下单 → 支付 → 加工 → 取镜
node deploy/seed/stores.js    # 多门店补齐（默认 2、3 号店），让每家门店的店铺端都有数据
$env:MYSQL_PASSWORD='root'; node deploy/seed/scenario.js   # 补齐 14 天号源、优惠券、低库存、待审批退款、30 天经营数据
```

`demo.js` 会生成：明天起的号源、2 条预约（1 条已到店）、2 份验光单（1 份高风险已复核）、3 个订单（待支付 / 待取镜 / 已取镜）、库存与报表抽查。

`stores.js` 会为每家门店各自跑一遍：8 天 × 8 时段号源（覆盖该店全部验光师）、3 条预约（含到店核销）、验光建档（含 1 条高风险待复核 + 2 条历史处方供屈光趋势对比）、4~5 个订单（待审核 / 待支付 / 加工中 / 已取镜）、主推 SKU 补货、3 张镜架调修单（待受理 / 处理中 / 已完成）、2 张敏感访问工单（1 张已批准、1 张待审批），结果写入 `evidence/multi-store-seed.json`。

脚本还会给会员偏少的门店补顾客（2、3 号店各补到 3 位），新会员可直接在顾客端登录：

| 手机号（= 登录账号） | 姓名 | 门店 | 密码 |
|---|---|---|---|
| 13900139001 | 林嘉禾 | SM广场店 | 123456 |
| 13900139002 | 许安然 | 集美万达店 | 123456 |
| 13900139003 | 蔡明轩 | 集美万达店 | 123456 |

补会员用「注册接口 + 一条 UPDATE 绑定门店」（会员列表按 `store_id` 过滤，注册接口不带门店）；脚本只在账号还没有门店归属时才绑定，已属门店的会员一律不动。需要本机 `mysql` 客户端，路径可用环境变量 `MYSQL_EXE` 覆盖。

两个脚本都可重复执行（号源按「验光师 + 日期 + 时段」去重，预约/订单用固定 `requestId`，验光单当天已有则复用）。

`scenario.js` 使用固定请求号，可重复执行；需要 `MYSQL_PASSWORD` 才能把经营记录回填到最近 30 天，并需要本机 `mysql.exe`（`MYSQL_EXE` 可覆盖路径）。隔离环境的 `start-local.ps1 -Demo` 会通过 `frontend-v2/demo.mjs` 生成同类场景，不依赖本机业务库。

做完整改验收后想清掉脚本留下的预约残留（只保留 `demo-` / `stores-` 前缀的种子预约，并把占用的号源名额还回去）：

```powershell
$mysql = 'E:\code\mysql\server\bin\mysql.exe'
Get-Content deploy\seed\cleanup-test-appointments.sql -Raw |
  & $mysql -uroot -proot --default-character-set=utf8mb4
```

---

## 4. 入口与演示账号

| 入口 | 地址 | 账号 |
|---|---|---|
| 统一入口 | <http://localhost:5180> | 点三个卡片分流 |
| 顾客端 | <http://localhost:5181> | `customer01 / 123456`（显示名：测试账号），或手机号 `13800138001` |
| 店铺端 | <http://localhost:5182> | `manager01 / opto01 / sales01 / lab01 / qc01`，密码 `123456` |
| 管理端 | <http://localhost:5183> | `hq01 / admin / hqAdmin01`，密码均为 `123456` |

| 账号 | 角色 | 门店 |
|---|---|---|
| admin / hqAdmin01 | SYS_ADMIN + HQ_OPS（双角色） | 全部 |
| hq01 | HQ_OPS | 全部 |
| manager01 / 02 / 03 | STORE_MGR + ORDER_AUDIT（订单审核） | 1 / 2 / 3 |
| opto01 | OPTOMETRY + LAB + QC（一人多岗） | 1 |
| opto02 / opto03 | OPTOMETRY | 2 / 3 |
| sales01 / 02 / 03 | SALES | 1 / 2 / 3 |
| lab01 | LAB（独立加工技师岗位） | 1 |
| qc01 | QC（独立质检员岗位） | 1 |
| customer01 / 02 | CONSUMER | 1 / 1 |

新增真实化会员账号：`linxiaowen`、`chenyufan`、`suwanqing`、`zhouziang`、`zhaojiayi`，密码均为 `123456`。新增门店员工：

| 门店 | 新增账号 |
|---|---|
| 中华城店 | `xuzhiyuan`（验光）、`linxiao`（店员） |
| SM广场店 | `yangzhixing`（店长/审核）、`huangjing`（验光/质检）、`gaocheng`（加工/质检）、`luojiayi`（店员） |
| 集美万达店 | `zhenghao`（店长/审核）、`weilan`（验光/质检）、`pengbo`（加工/质检）、`tangxin`（店员） |

> 管理端「一个端两个视角」：运营视角（总部运营）看商品/门店/会员/券/报表/审计/账号与授权；平台视角（系统管理员）看账号/审计/角色管理/字段策略。双角色账号首次默认运营视角，之后沿用上次有效视角，可在顶栏切换；视角必须由账号真实角色推导。
> 店铺端导航按岗位过滤：无 `OPTOMETRY` 不显示验光建档；「处方复核」店长可操作、总部/管理员仅督办；「员工授权」仅店长/总部/管理员可见。完整口径见 [docs/权限矩阵.md](docs/权限矩阵.md)。

---

## 5. 答辩演示｜在中华城店配完一副眼镜

从内层仓库根目录运行。首次演示或代码有更新时先构建，再启动隔离环境。

```powershell
pwsh -NoProfile -File deploy/verify/check-phase3.ps1 -Mode Build -Offline
pwsh -NoProfile -File deploy/verify/run-phase1.ps1 -Demo
```

隔离环境使用临时库，本轮密码由终端打印。投影前分别登录，三个门店账号分别使用浏览器配置文件，可给窗口标上中文岗位。演示结束在原终端按回车清理本轮数据。

| 窗口 | 账号 | 预打开 |
|---|---|---|
| 顾客 | `stage3_customer` | [预约验光](http://127.0.0.1:19181/booking) |
| 店长 | `stage3_manager` | [今日待办](http://127.0.0.1:19182/todo) |
| 验光师 | `stage3_optometry` | [待验光顾客](http://127.0.0.1:19182/optometry) |
| 订单审核 | `stage3_audit` | [今日待办](http://127.0.0.1:19182/todo) |

| 时间 | 现场操作 |
|---|---|
| 0:00–0:45 | 顾客展示今天在中华城店的预约 `DEMO-CHECKIN`。店长从「待签到」打开这条预约并签到，复制验光链接交给验光师。 |
| 0:45–2:00 | 验光师打开同一条预约并建档。可用演示值为右眼 SPH −7.00、CYL −1.00、AXIS 170，左眼 SPH −6.50、CYL −0.50、AXIS 10，双眼 PD 63。提交后复制处方复核链接，店长打开并通过。 |
| 2:00–3:30 | 顾客在中华城店选有库存的镜架和镜片，结算绑定刚生成的处方，选择到店取镜。审核岗刷新今日待办，按本轮订单号打开并通过，顾客回到该订单模拟支付。 |
| 3:30–5:30 | 店长刷新「待加工」，按同一订单号打开加工单，推进选片、磨边、装配、质检、包装和到店。点击「打开取镜订单」，输入顾客出示的六位取镜码，再回顾客端确认「已完成」。取镜码可能含字母。 |

签到只在预约当天开放。现场从预置的当天预约起步，另约时段、智能顾问、返工和总部报表可放在问答环节。排练时记住本轮处方号和订单号，关闭隔离环境后重启可重新生成演示数据。

---

## 6. 验证脚本（答辩可直接跑、直接截图）

| 脚本 | 作用 | 期望 |
|---|---|---|
| `node deploy/verify/pages.js` | 按页面逐个调用核心接口 | 26/26 通过 |
| `node deploy/verify/authz.js` | 越权与接口鉴权 | 全部 PASS |
| `node deploy/verify/concurrency.js` | 库存并发（20 抢 10）、号源并发（20 抢 5） | 2/2 PASS |
| `node deploy/verify/manager-scope.js` | 店长数据范围与营业状态 | PASS |
| `node deploy/verify/points.js` | 积分抵扣与支付奖励一致性 | PASS |
| `node deploy/verify/product-image.js` | 商品图片上传与访问 | PASS |
| `node deploy/verify/rectification.js` | 跨店签码/调阅/审计/绑方、库存阈值、展示名与商品实图 | 12/12 PASS |
| `node deploy/verify/phase1-security.js` | 本轮修复的鉴权 / 脱敏 / 唯一键 / 审计真实性 | 13/13 PASS |
| `node deploy/verify/button-scan.js` | 静态盘点三端全部按钮（文案/接口/loading/护栏） | 生成 `docs/button-audit/inventory.md` |
| `node deploy/verify/button-dead-scan.js` | 按钮死链（处理函数未定义） | 0 个 |
| `node deploy/verify/button-actions.js` | 按按钮真实调用方式打后端（权限/入参/副作用） | 48/48 PASS |
| `node deploy/seed/demo.js` | 演示数据重建 + 主链路端到端断言 | 全部通过 |
| `node deploy/seed/scenario.js` | 补齐优惠券、低库存、待审批退款、最近 30 天经营数据 | 演示场景齐全 |
| `pwsh -File deploy/verify/check-phase3.ps1 -Mode Full` | Maven 单测 + 前端测试/构建 + 隔离回归 + 浏览器验收 | 全链路 PASS |
| `cd frontend-v2 && npm test && npm run typecheck && npm run lint` | 前端 17 项单测、类型渐进检查与代码规范 | 全部通过 |

结果会写入 `evidence/*.json`，可直接作为论文第 6 章与答辩证据。本轮三端真实浏览器验收另完成 14/14 项，结果见 `evidence/browser-result.json`，页面截图位于 `evidence/browser-*.png`。

---

## 7. 已实现能力

**基础与安全**
- 网关 JWT + 每请求实时授权快照；账号停用/强制下线后旧令牌立即失效
- 用户-角色多对多、菜单由数据库驱动、`@RequireRole` + Service 层数据范围校验；角色码统一收敛到 `RoleCode` 常量
- 临时岗位授权（≤7 天）、单据级授权（RX_REVIEW，指定验光单）、验光字段三级披露（FULL/MASKED/HIDDEN）
- 登录失败限流（5 次/15 分钟）、密码 BCrypt、共享终端切换使用人
- **角色管理页**：平台视角编辑角色-菜单授权（`sys_role_menu`），SYS_ADMIN 角色行只读；撤授权后导航与路由守卫即时生效
- **账号与授权双视角**：运营视角（HQ_OPS）管理账号/临时授权/强退，启停仅 SYS_ADMIN；店铺端新增「员工授权」页（店长限本店）
- **本轮安全收口**：未支付订单不能绕过支付推进履约、营收报表拒绝消费者、字段策略接口收窄 SYS_ADMIN 且禁止自我提权、入库门店校验、ORDER_AUDIT 纳入本店数据范围、处方复核口径统一（店长+单据授权，总部仅督办）、号源明细仅门店岗位可见
- **本轮修复（历史）**：验光师接口鉴权 + 手机号/证件号脱敏；会员手机号按角色脱敏（本人可见完整）；审计记录真实操作人/IP/traceId；积分流水唯一键与并发幂等

**门店与验光**
- 门店档案与营业状态、验光师档案、排班号源批量生成、预约（创建/改期/取消/到店核销）
- 验光建档 OD/OS 全字段、负柱镜统一规范化、单眼瞳距、处方有效期、草稿与历史更正
- 顾客可查看历次验光与 OD/OS 等效球镜趋势，并签发 10 位、30 分钟有效的跨店调阅码；他店员工仅获得本人、本店限时只读权限，调阅写审计
- 处方质控：高度近视/高散光/屈光参差三条患者风险（等效球镜判定）→ 店长复核；老视/渐进只做验配提示
- 下单闸门：草稿/待复核/已驳回/已过期处方一律不能履约；复核人不得是原验光师

**交易与履约**
- 商品 SPU/SKU、镜架几何 A/B/DBL/ED、库存三态、商品实图与图片上传
- 门店库存统计、SKU/状态筛选、在库/锁定/可用量、入库与预警阈值管理；店长/总部可写，店员只读
- 下单幂等、库存条件更新防超卖、锁定/确认/释放、取消/超时补偿、孤儿锁对账
- 待审核/待支付订单可绑定有效处方；订单列表与详情展示会员名、门店名和处方号，绑方写订单事件
- 订单状态机 10 状态、状态事件、模拟支付、6 位取镜码核销、优惠券与积分闭环；审核/支付/退款使用版本校验与持久补偿任务
- V53 历史数据对账：已生成差异清单并取消 52 笔历史测试/演示待审核订单、释放 7 件无主锁、补齐 1 张加工单并同步 1 笔待取镜订单、修正 3 个历史号源占用；对账异常写入 `stock_reconciliation_issue` 供人工处理
- **订单独立审核**：`ORDER_AUDIT` 岗位审核通过/驳回（不能自审、驳回必填原因），审批记录落 `order_audit`；驳回自动退库存/券/积分；通用推进不能绕过审核与支付
- 取镜码按角色裁剪：无核销权限的岗位在订单详情/列表拿不到取镜码
- 加工单 6 工序，工序推进统一走状态机（本轮修复绕过问题），到店自动转待取镜；**质检节点只有质检岗/店长/总部能完成**，普通工序由加工技师推进

**三端前端（frontend-v2）**
- 顾客端：就近预约、选镜（门店库存三态）、结算（镜片类型/取镜方式/券/积分）、**支付**、订单时间线、**取镜码**、验光报告、积分、消息中心、订单按状态分组、**镜架调修申请与进度**
- 店铺端：今日待办（真实聚合）、预约管理、**号源管理**（总量/按日期/按验光师只读统计）、验光建档、处方复核（店长可复核/总部督办）、加工中心（工序职责分离）、订单管理与取镜核销、库存管理、**员工授权**（临时岗位 + 单据级复核授权）
- 管理端：`sys_menu` 驱动导航 + 双视角、ECharts 经营看板、商品管理（含 SKU/图片）、门店管理、**排班号源**（跨门店统计）、会员管理、营收报表、优惠券模板、账号与授权（双视角）、审计日志、**角色管理**、字段策略、**智能体运行统计**
- 公共层：`packages/{api,shared,ui,composables}`，Element Plus 按需引入、ECharts 按需加载、Vite 拆包；ESLint、Prettier、TypeScript 渐进检查和前端自动化测试
- 五个业务服务提供 `/doc.html` 接口文档；交易服务接入 Sentinel，库存浏览异常时交易服务捕获并返回 `UNKNOWN`（Sentinel 降级工厂同时保留），库存写操作降级为 503，不伪装成功

---

## 8. 明确未实现 / 后续路线

| 项 | 状态 |
|---|---|
| 跨店库存调拨、区域组织层 | 未做；跨店处方授权调阅已完成 |
| 质检记录与返工单 | 未做（状态机可回退，但无质检单据） |
| 已支付订单退款/退货 | 已完成：申请、审核、库存回补、券与积分恢复 |
| Excel 导入历史档案、验光报告 PDF | 未做 |
| 复查计划页面 | 后端定时任务与顾客屈光趋势图已有，复查计划页面未接 |
| Nacos Config、独立链路追踪平台 | 未引入；已实现 Sentinel 降级、Knife4j 文档与全链路 Trace ID |
| Agent 多轮记忆 / 会话表 / RAG / 流式输出 | 未做（本轮按要求暂不实施）；智能体运行统计已实现 |
| 前端单元测试、CI、压测报告 | 已补前端单测、GitHub Actions CI 与 load50 压测脚本 |
| 旧前端 `frontend/admin-web` | 已移除；安全基线提交 `cbc7ad7` 前的 Git 历史仍可用于论文对照 |

---

## 9. 常见问题

**① 服务启动报 `NacosException`**：本机模式请确认启动参数带 `--spring.profiles.active=local`（`start-local.ps1` 已处理，静态发现，不依赖 Nacos）。

**② 启动报 `Access denied for user 'root'`**：改 6 个 `application-local.yml` 的 `password` 与 `deploy/.env`。

**③ 表不存在或版本不对**：执行 `pwsh -File deploy/database/migrate.ps1 -Mode Verify` 查看版本；空库用 `-Mode InitDemo`，已有库按 §3.2 执行 `Upgrade` / `Repair`。不要对已有业务库运行初始化脚本。

**④ 登录返回「用户名或密码错误」**：确认 `ml_user.sys_user` 有种子数据；顾客可用账号名或手机号登录。

**⑤ 前端 `npm run build` 报 `esbuild ... Access is denied`（Windows）**：杀软占用了 `%TEMP%`，把临时目录指到工作区：

```powershell
$tmp = Join-Path (Get-Location) '.tmp-build'; New-Item -ItemType Directory -Force $tmp | Out-Null
$env:TEMP=$tmp; $env:TMP=$tmp
npm run build -w @ml/customer
```

**⑥ 端口被占用**：先跑 `stop-local.ps1`；三端端口固定 5181/5182/5183，入口 5180，后端 8080~8085。

**⑦ 商品名显示成 `æ´é¾™ BJ1234 çº¯é’›` 这类乱码**：导入 SQL 时客户端字符集不是 `utf8mb4` 造成的双重编码（`deploy/database/**/*.sql` 本身是 UTF-8，文件没问题）。先按 §3.2 用 `--default-character-set=utf8mb4` 重新导入；若库已有数据不能重跑，就按下面这条把受影响的行改回来（示例是 `product_spu.id = 1`）：

```sql
USE ml_trade;
UPDATE product_spu
SET name = '暴龙 BJ1234 纯钛全框', brand = '暴龙',
    material = '纯钛', frame_shape = '全框 方框', face_fit = '圆脸、鹅蛋脸'
WHERE id = 1;
```

排查范围可参考：`product_spu(name/brand/material/frame_shape/face_fit)`、`store(name/address)`、`optometrist(name/title/intro)`、`member(name)`、`sys_user(real_name)`，出现 `æ`/`ç`/`å` 开头的字段基本就是这个问题。

---

## 10. 文档索引

| 文档 | 内容 |
|---|---|
| [09-毕设需求分析与增补方案](../09-毕设需求分析与增补方案.md) | 题目解构、六维评分、缺口矩阵、22 项增补候选、按日历的路线 |
| [docs/整改验收报告.md](docs/整改验收报告.md) | 本轮整改项、最终构建/运行结果与验收证据索引 |
| [docs/权限矩阵.md](docs/权限矩阵.md) | 9 角色 × 页面 × 动作 × 数据范围 × 字段披露的唯一真相源（论文第 4 章直接引用） |
| [docs/前端设计说明.md](docs/前端设计说明.md) | Apple HIG 落地：设计令牌、共享组件、页面级规则（论文"界面设计原则"一节） |
| [docs/Phase1-验收报告.md](docs/Phase1-验收报告.md) | Phase 1 历史改动与验证结果 |
| [docs/按钮审计报告.md](docs/按钮审计报告.md) | 162 个按钮的功能与设计审计：问题、修复、R1–R7 判定 |
| [docs/六项决策落地记录.md](docs/六项决策落地记录.md) | 取镜码裁剪、菜单守卫、运营看审计、字段级校验、死分支清理、订单审核岗 |
| [docs/项目审核与改进记录.md](docs/项目审核与改进记录.md) | 历史审核结论与能力边界 |
| [docs/需求分析纠错清单.md](docs/需求分析纠错清单.md) | 需求文档 26 处修订点 |
| [docs/数据库盘点报告.md](docs/数据库盘点报告.md) | 优化后五库 46 张表、约束、索引与版本管理现状 |
| [docs/验收测试矩阵.md](docs/验收测试矩阵.md) | 文档 15 个核心验收场景与自动/人工测试映射 |
| [evidence/data-reconciliation-20261215.json](evidence/data-reconciliation-20261215.json) | V53 修复前的分类差异清单 |
| [evidence/data-reconciliation-after-20261215.json](evidence/data-reconciliation-after-20261215.json) | V53 修复后的对账结果 |
| [docs/v1.2需求对齐说明.md](docs/v1.2需求对齐说明.md) | 权限/流程类需求的代码落点 |
| [evidence/答辩证据.md](evidence/答辩证据.md) | 可截图证据清单 |
