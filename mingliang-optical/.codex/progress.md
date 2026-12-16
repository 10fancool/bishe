# 第一阶段实施记录

2026-12-14 · 分支 `codex/backend-database-phase1` · 基线 `b29ee3f`

| 提交 | 内容 |
| --- | --- |
| `2547c23` | 修复 04、40 在空库初始化时的差异。新增 50、51 增量迁移、数据校验、备份与只读对账。 |
| `17b1731` | 拆分交易服务，增加预占与补偿，处理预约、验光、加工、领券、登录刷新并发，优化批量查询和报表。 |
| `34536a2` | 新增本机隔离的六服务集成回归脚本。 |

## 代码入口

- `backend/ml-trade` 中 `OrderCreateService` 负责下单、价格及抵扣，`OrderQueryService` 负责范围过滤、列表及展示字段，`OrderService` 管理状态变更，`OrderSettlementService` 在库存确认后完成支付或退款。提醒与回收分别见 `OrderReminderService` 和 `OrderRecycleService`。
- `CompensationQueue` 和 `CompensationService` 把操作写入 `ml_trade.business_compensation`。下单前写入失败回收任务，订单提交时同事务移除。支付、退款采用订单待处理标记和持久任务。取消释放、奖励及冲销失败可重试。调度默认间隔 15 秒，连续失败 8 次后转人工。有效性以库存台账、积分业务流水和订单状态为准。
- `backend/ml-inventory` 中 `StockService` 统一预占、释放、确认、回补，按门店和 SKU 固定顺序处理，重复请求复用订单台账。`StockReconcileService` 检测余额不符与超时。人工调拨按门店顺序加锁。
- `backend/ml-store` 中 `AppointmentService` 校验原状态和版本，`OptometryService` 处理处方更正、复核及授权，`PublicStoreController` 过滤已过时段。数据库限制同会员重复占用同一时段。
- `backend/ml-user` 中 `MemberService` 串行处理同会员积分并基于原流水冲销，`UserSessionService` 条件更新旧刷新令牌。批量展示查询保留调用人和门店范围。

## 本机数据核对

在 127.0.0.1 的 3306 端口升级了 `ml_user`、`ml_store`、`ml_trade`、`ml_inventory`、`ml_agent` 这组业务库。原 41 张表、461 个字段均已核对，升级后 44 张表、496 个字段。校验时 233 笔订单中 161 笔有支付时间，实付汇总 93,339.00 元。库存总量 537，锁定 7，积分总额 67,179。已为已支付订单生成 183 条按商品汇总的确认明细。

| 保留的历史差异 | 处理建议 |
| --- | --- |
| 52 笔待审核订单共 59 件缺少可证明的有效预占 | 最后流水为 RELEASE 的明细 49 条，LOCK 的明细 10 条但库存余额无法支持。审核通过前重新校验，缺货时由门店处理。 |
| 7 件原有锁定无法匹配订单 | 保存为 `legacy_locked`。核对盘点记录和原始流水后再决定是否调整。 |
| 2 笔订单与加工状态不一致 | 1 笔 LAB 缺加工单，1 笔 PENDING_LAB 对应已完成加工单。需要核对实际工序和取镜记录。 |
| 3 个过去的号源已占数量与预约记录不符 | 对照预约变更流水，保留原始计数。 |
| 核对时未来可预约时段为 0 | 使用真实排班通过 `POST /api/store/slots/batch` 生成。测试排班仅存在于隔离环境。 |

按 [验证与恢复](verification.md) 的 Reconcile 模式查看具体编号。新产生的任务仍可通过 [接口说明](api-changes.md) 中的补偿列表检查。
