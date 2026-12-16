# 第一阶段接口交接

网关前缀为 `/api`，下表省略此前缀。读取统一响应体 `code`、`msg`、`data`。HTTP 成功仍需判断业务码。原有接口路径继续提供。

## 交易和处方

| 接口或字段 | 前端处理 |
| --- | --- |
| `POST /trade/orders` | 同一次提交复用 `requestId`，最多 64 字符。经办人、会员、门店及商品变更后使用新的请求号。相同 SKU 的库存预占合并数量，订单明细仍逐行保存。 |
| `GET /trade/orders/{orderNo}` | `data.order` 新增 `version`、`updateTime`、`auditTime`、`payDeadline`、`arrivedTime`、`cancelTime`、`cancelReason`、`finishTime`、`pendingAction`。历史数据允许为空。 |
| 审核、支付、售后 | 审核通过后按 `payDeadline` 倒计时，默认 30 分钟。定制或含镜片的订单支付前须绑定有效处方。处方 `superseded=true` 表示已更正，历史订单仍展示原处方。 |
| `pendingAction` 为 `PAY` 或 `REFUND` | 订单仍可处于 `PENDING_PAY` 或 `REFUND_REQUESTED`，`/next` 返回空数组。禁用重复操作，刷新详情。售后单 `APPROVED` 只表示审核通过，订单 `REFUNDED` 才表示退货处理完成。积分可能稍后到账。 |
| `POST /trade/orders/{orderNo}/advance?target=CANCELLED` | 仅用来取消允许取消的订单。审核、支付、加工、取镜和售后各走原专用接口。加工单可能出现 `CANCELLED`。 |
| 业务码 409 和 503 | 409 先刷新并核对最新状态。503 如提示已受理，先查订单，等待处理完成。其他 503 需按具体错误处理。保留客户输入，避免盲目重放写请求。 |

## 报表和运维

- `GET /trade/report/summary` 与 `GET /trade/report/dashboard` 接收可选的 `dateFrom`、`dateTo`，格式为 `YYYY-MM-DD`。默认包含结束日期在内的 30 个自然日，起止日期均计入。店长限本店，总部和系统管理员可见全部门店。
- `total.totalAmount`、`daily[].amount`、`stores[].amount`、`categories[].amount` 都按支付时间汇总实付金额，排除已取消、已退款订单。过往期间可能因退款发生变化。品类按行金额比例分摊至分，`grossAmount` 保留折前金额。总览提供 `pointsDiscount` 和 `couponDiscount`。
- `orderStatus[]` 按创建时间和当前状态计数，含 `orders`、`processing`。拆分查询使用 `GET /trade/report/order-status`、`/trade/report/revenue-trend`、`/trade/report/category`，日期参数相同。
- `GET /inventory/report/overview?storeId=1` 可省略门店编号，按权限返回各店 SKU 数、数量、锁定、可用、历史占用、缺货和低库存品项数。`legacyLocked` 已计入 `locked`。
- `GET /trade/compensations?afterId=0` 仅总部运营及系统管理员可用，按 ID 升序每次最多 100 个未完成任务。状态为 `PENDING` 或 `MANUAL`。排查原因后可对 `MANUAL` 调用 `POST /trade/compensations/{id}/retry`。返回成功表示重新排队，仍需核对最终状态。
- `GET /store/public/availability?date=YYYY-MM-DD` 的 `remaining` 与 `availableCount` 都表示仍可预约的时段数。已开始的时段不可选。同会员同一时段限一笔有效预约，签到仅限预约当天。
- 内部批量名称查询、批量预占和退库、积分冲销接口只供服务间调用。浏览器继续调用业务接口。

## 第三阶段 · 2026-12-15

- `GET /trade/orders/{orderNo}` 在 `data.order.requiresPrescription` 返回是否定制或含镜片，支付共用此规则。老响应缺字段时顾客端保留旧判断和 409 补绑提示。已经绑定的处方仍须通过有效性检查。
- `GET /inventory/list` 与 `GET /inventory/sku/{skuId}?storeId=…` 增加 `legacyLocked` 和 `available`。可用量只减一次 `locked`，其中已含历史锁定。
- 人工入库、出库、调拨、盘点原路径不变。传入不超过 64 字符的 `bizNo`，同号同经办人同参数的重试只生效一次。换人或变更参数返回 409。迁移 52 前的手工流水只保留号码用于防重，无法证明原请求相同的要人工核对。旧调用可省略业务号，自动生成的号码不保证不同请求之间去重。上线前先迁移 52。
- `POST /agent/chat` 保留 `message`、`sessionId`、`memberId`，问题最多 500 字，会话号最多 64 字符。可另传正整数 `storeId`、`spuId`、`recordId` 和 `date`（YYYY-MM-DD）。顾客会员身份始终取登录上下文，员工代客需要指定会员，业务服务仍校验权限。
- 回答增加 `source`、`fallback`、`slots`。DIRECT 表示业务查询，MODEL 表示模型参与，FALLBACK 表示转本地服务，UNAVAILABLE 表示查询未完成。判断外部模型是否连通不能只看 `model` 和 `fallback`。步骤只含工具名，不再向前端回传工具参数、原始结果或异常细节。探针不展示密钥配置和模型地址。
- `create_appointment` 只产生最多 5 个公开可约时段，选中时段后需在界面确认，再用原 `POST /store/appointments` 和现有请求号机制提交。成功依据是门店接口返回 BOOKED。竞争失败要刷新重选，响应丢失先查看「我的预约」。
