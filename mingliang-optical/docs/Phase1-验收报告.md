# Phase 1 验收报告

> 执行日期：2026-12-03
> 目标：在 12-20 基地演示前，闭合 frontend-v2 主链、补齐三端作业面、修复安全与正确性缺口、建立可复现演示数据。
> 结论：**7 项任务全部完成并通过验证**；后端 39 个单元测试、7 个回归脚本、端到端演示链路全部通过；浏览器实跑三端均已接通真实接口。

---

## 1. 完成度总览

| # | 任务 | 状态 | 关键证据 |
|---|---|---|---|
| 1 | 顾客端闭合「下单→支付→取镜码→订单详情」 | ✅ | `OrderDetail.vue` 支付入口 + 取镜码卡片；订单 C 停在待支付可供演示 |
| 2 | 店铺端补齐验光建档/处方复核/加工六工序/预约核销 | ✅ | 新增 4 页 + 今日待办真实聚合；截图 `ui-v2-console-todo.png` |
| 3 | 管理端接 `sys_menu` + 商品/会员/门店/审计页 | ✅ | 运营视角 5 项、平台视角 4 项，切换视角后导航与数据同步变化；截图 2 张 |
| 4 | 后端安全四连修复 | ✅ | `phase1-security.js` 13/13 PASS |
| 5 | 可复现演示数据脚本 | ✅ | `deploy/seed/demo.js` 全链路断言通过，结果落 `evidence/demo-seed-result.json` |
| 6 | 前端收口为 v2 单入口 | ✅ | `start-local.ps1` 只拉起 v2 三端；入口页 5180 指向 5181/5182/5183 |
| 7 | 全量验证 | ✅ | 后端构建+39 用例、四端生产构建、7 个回归脚本、端到端实跑 |

---

## 2. 代码改动清单

### 2.1 后端（12 个文件 + 1 个迁移脚本）

| 文件 | 改动 |
|---|---|
| `ml-store/.../controller/OptometristController.java` | 5 个接口补 `@RequireRole({STORE_MGR,HQ_OPS,SYS_ADMIN})` |
| `ml-store/.../service/OptometristService.java` | 列表/详情脱敏 phone/certNo；写操作补门店归属校验；回传掩码时保留库中原值 |
| `ml-store/.../controller/StoreController.java` | 门店内验光师列表脱敏 |
| `ml-user/.../controller/MemberController.java` | 会员列表统一脱敏；本人查本人返回完整 |
| `ml-user/.../vo/MemberVO.java`（新增） | 脱敏后字段名不变，前端无感 |
| `ml-user/.../vo/UserAdminVO.java` + `UserAdminController.java` | 账号列表手机号脱敏 |
| `ml-user/.../service/AuthService.java` | **新增手机号登录**：账号名未命中且输入为 11 位手机号时，按 `member.phone` 反查绑定账号 |
| `ml-user/.../service/MemberService.java` | 积分先写流水后改余额；唯一键冲突按"已处理"返回，保证幂等 |
| `ml-user/.../controller/AuditController.java` + `AuditService.java` | 审计接口接收并落库 IP / traceId |
| `ml-trade/.../service/AuditReporter.java` | 真实操作人、`X-Forwarded-For`、MDC traceId |
| `ml-trade/.../service/LabService.java` | 加工推进统一走 `OrderStatus.canTransit`：seq1→LAB、seq4→PENDING_QC、seq6→PENDING_PICKUP，重复推进幂等 |
| `ml-trade/.../controller/LabController.java` | 推进接口补 `QC` 角色 |
| `ml-common/.../util/MaskUtils.java`（新增） | `maskPhone` / `maskCertNo` |
| `deploy/database/migration/31_point_log_unique.sql`（新增） | 先去重再建 `uk_member_biz` 唯一键，可重复执行 |

新增单元测试：`LabServiceTest`(5)、`AuditReporterTest`(2)、`MemberServiceTest`(2)，共 **39 个用例全部通过**。

### 2.2 前端共享层

| 文件 | 改动 |
|---|---|
| `packages/api/src/index.js` | 补齐三端所需接口：`store/optometrist/optometry/appointment/lab/inventory/product/coupon/report/audit/userAdmin`，修正 `notify.readOne(id, memberId)` 签名 |
| `packages/shared/src/index.js` | 新增业务字典与格式化：预约/复核/风险/表单状态、六工序、验光方式、镜片/取镜类型、券状态、`diopter/axisText/equivalentSphere/percentText/todayText` |
| `packages/ui/src/tokens.css` | Element Plus 主题对齐（`--el-color-primary` 等）、通用工具类、窄屏兜底 |

### 2.3 三端应用

| 端 | 新增 | 改造 |
|---|---|---|
| 顾客端 | `Points.vue`、`Messages.vue`、`storePref.js` | `OrderDetail`（支付+取镜码+时间线）、`Checkout`（镜片/取镜/券/积分）、`Shop`（门店选择）、`Home`（入口修复）、`Orders`（去支付）、`Login`/`AuthDialog`（手机号或账号） |
| 店铺端 | `Optometry.vue`、`Review.vue`、`Lab.vue`、`Appointments.vue`、`ConsoleShell.vue`、`nav.js`、`utils.js`、`console.css` | `Todo.vue`（真实聚合）、`Orders.vue`（详情抽屉+状态推进） |
| 管理端 | `AdminLayout.vue`、`navigation.js`、`Products.vue`、`Stores.vue`、`Members.vue`、`Coupons.vue`、`Report.vue`、`Users.vue`、`Audit.vue`、`Policies.vue`、`admin.css` | `router`、`session`（视角/刷新）、`Home.vue`（真实指标） |

### 2.4 脚本与文档

- `deploy/seed/demo.js`（新增）：号源、预约、验光、复核、下单、支付、六工序、取镜、库存与报表抽查，含断言。
- `deploy/verify/phase1-security.js`（新增）：13 条安全与正确性断言。
- `deploy/verify/concurrency.js`：修正号源用例（员工代客预约需 `delegationReason`）。
- `start-local.ps1` / `stop-local.ps1`：改为拉起 frontend-v2 三端 + 入口页；停止脚本按端口回收前端进程。
- `portal/index.html`：三个入口分别指向 5181/5182/5183。
- `README.md`：按当前真实能力重写。

---

## 3. 验证结果

### 3.1 构建与单测

| 项 | 结果 |
|---|---|
| 后端 `mvnw clean package` | BUILD SUCCESS |
| 单元测试 | **39 个用例 / 0 失败**（user 4、store 14、trade 18、agent 3） |
| 前端生产构建 | customer / console / admin / portal **4/4 EXIT=0** |

### 3.2 回归脚本

| 脚本 | 结果 |
|---|---|
| `pages.js` | 26/26，失败 0 |
| `authz.js` | 全部 PASS（消费者越权、门店范围、admin 全通） |
| `concurrency.js` | 库存 12 抢 10 → 10 成功 2 失败、支付后 qty=0 locked=0；号源 capacity=5、20 抢 → 5 成功 15 失败、booked=5 |
| `manager-scope.js` | 张敏仅见门店 1；跨店 403；审计不可见 |
| `points.js` | 抵扣/奖励/余额流水一致 |
| `product-image.js` | 上传与静态访问正常 |
| `phase1-security.js` | **13/13 PASS** |
| `demo.js` | 全部步骤通过 + 断言通过 |

### 3.3 安全验收明细（`phase1-security.js`）

```
PASS 匿名访问验光师列表被拒绝（401）
PASS 顾客访问验光师列表被禁止（403）
PASS 店长可访问验光师列表
PASS 验光师手机号已脱敏（139****0001）
PASS 验光师证件号已脱敏（YS-2****0234）
PASS 店长查看会员列表时手机号已脱敏
PASS 顾客不能查会员列表（403）
PASS 顾客可查看本人完整手机号
PASS point_log 存在业务唯一索引 uk_member_biz
PASS point_log 无重复业务号
PASS 审计记录包含真实操作人（customer01）
PASS 审计记录包含请求 IP（127.0.0.1）
PASS 审计记录包含 traceId
```

### 3.4 端到端演示链路（`demo.js` 输出摘要）

| 环节 | 实际结果 |
|---|---|
| 号源 | 门店 1/2 各 2 位验光师，未来 7 天各 49 个号源 |
| 预约 | AP20261203567027 2026-12-04 09:00；另一单核销为 ARRIVED |
| 验光 | 常规处方 NORMAL/NOT_REQUIRED；高风险处方 HIGH（高度近视 SE≤-6.00D）→ 店长复核 APPROVED |
| 订单 | A=待取镜、B=已取镜、C=待支付 |
| 支付与加工 | A 六工序推完 → PENDING_PICKUP，取镜码 8NPMBZ |
| 库存 | SKU 52□18-145 qty=13 locked=2 available=11 |
| 报表 | `/trade/report/summary` 返回 scope/dateFrom/dateTo/total/daily/stores |

### 3.5 浏览器实跑（截图见 `docs/phase1-evidence/`）

| 页面 | 截图 | 观察 |
|---|---|---|
| 统一入口 | [ui-v2-portal.png](phase1-evidence/ui-v2-portal.png) | 三个入口 + 演示账号，指向 v2 三端 |
| 管理端·运营视角 | [ui-v2-admin-ops.png](phase1-evidence/ui-v2-admin-ops.png) | 营收 ¥45457、订单 90、门店 3；门店营收对比；导航仅 5 项（由 `sys_menu` 过滤） |
| 管理端·平台视角 | [ui-v2-admin-platform.png](phase1-evidence/ui-v2-admin-platform.png) | 切换后导航变为账号/字段策略/审计；审计表显示真实操作人 admin |
| 店铺端·今日待办 | [ui-v2-console-todo.png](phase1-evidence/ui-v2-console-todo.png) | 待复核 1 / 今日预约 1 / 待加工 78 / 待取镜 2，均来自后端聚合 |

---

## 4. 过程中发现并修复的额外问题

| 问题 | 现象 | 处理 |
|---|---|---|
| **顾客无法用手机号登录** | 登录页写"手机号"，但种子账号名是 `customer01`，按提示输入手机号必然 401 | 后端 `AuthService` 增加手机号→会员→账号反查；前端标签改为"手机号 / 账号" |
| 号源并发用例长期失败 | 员工代客预约未带 `delegationReason`，20 次全部被业务规则拦下，误判为"并发失败" | 修正验证脚本；商品正确、脚本过时 |
| 日期工具 UTC 偏移 | 种子脚本 `toISOString()` 在东八区把"明天"算成今天 | 改为本地日期格式化 |
| Windows 构建不稳定 | 杀软占用 `%TEMP%` 导致 esbuild 报 Access denied | README 常见问题给出 `TMP/TEMP` 重定向方案；`.gitignore` 忽略临时目录 |
| 管理端菜单硬编码 | 原 `Home.vue` 8 个菜单全指 `/home` | 改为 `sys_menu` → 路由映射，按视角过滤 |

> 说明：鉴权失败在本项目统一返回 **HTTP 200 + body.code=403**（全局异常处理器 + `R<T>` 约定），前端拦截器按 `code` 处理。验收脚本已按此约定断言，不把它误判成漏洞。

---

## 5. 遗留问题与下一步（Phase 2 候选）

1. **订单初始态仍是 `PENDING_AUDIT`**：顾客下单后需店铺端确认才能支付。当前作为"门店核对处方"的控制点保留；若希望顾客全自助，可改为直接 `PENDING_PAY`（需求文档 3.6.3 的"待审核"改名问题一并处理）。
2. **订单详情只显示 `storeId`**：`OrderDetailVO` 未带门店名，可后端补字段或前端二次查询。
3. **除订单外列表无分页**：会员/预约/加工/通知/审计仍全量返回，数据量上来前够用。
4. **管理端首屏 chunk 1.14MB**：Element Plus 全量引入，未做按需；演示无影响，论文可写"待优化"。
5. **后续题目兑现进度**：跨店处方调阅、Sentinel 降级、屈光趋势图已在 2026-12-04 本轮整改完成；跨店调拨、区域组织层、质检记录与返工仍未实现。
6. **答辩前收口**：旧版 `frontend/admin-web` 已于 2026-12-04 移除，历史可从安全基线 `cbc7ad7` 查阅；继续补 ER 图/功能结构图/测试用例表/参考文献（论文 01-03 初稿）。

---

## 6. 复现命令

```powershell
# 1) 全量构建（含 39 个单测）
cd backend; $env:JAVA_HOME='C:\Users\fancool\.jdks\temurin-17.0.20.1'; .\mvnw.cmd clean package

# 2) 启动
cd ..; powershell -ExecutionPolicy Bypass -File start-local.ps1

# 3) 重建演示数据
node deploy/seed/demo.js

# 4) 回归
node deploy/verify/pages.js
node deploy/verify/authz.js
node deploy/verify/concurrency.js
node deploy/verify/manager-scope.js
node deploy/verify/points.js
node deploy/verify/product-image.js
node deploy/verify/phase1-security.js
```
