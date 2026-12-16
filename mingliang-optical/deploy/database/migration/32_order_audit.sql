-- =========================================================
-- 订单审核：独立审核岗 + 审批记录
--
-- 背景：原 PENDING_AUDIT（待审核）是一道伪闸门——没有审核岗，
--       任意店员调用 advance 就能把订单推到待支付，职责分离不成立。
-- 本脚本补齐：
--   1) ml_trade.order_audit：每条审核动作一行（谁、何时、通过/驳回、原因），
--      与 order_event 互补：event 记状态变化，audit 记审批意见；
--   2) ml_user 新增角色 ORDER_AUDIT（订单审核岗），
--      并授予演示店长 manager01/02/03（小店由店长兼任审核，大店可设专职）。
--
-- 注意：脚本可重复执行。
-- =========================================================

-- ---------- 1. 交易库：审核记录表 ----------
USE ml_trade;

CREATE TABLE IF NOT EXISTS order_audit (
    id              BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_no        VARCHAR(32) NOT NULL COMMENT '订单号',
    action          VARCHAR(16) NOT NULL COMMENT 'PASS 审核通过 / REJECT 审核驳回',
    auditor_user_id BIGINT      NULL COMMENT '审核人账号 ID',
    auditor_name    VARCHAR(64) NULL COMMENT '审核人姓名（快照，防止账号改名后追溯不到）',
    remark          VARCHAR(255) NULL COMMENT '审批意见；驳回时必填',
    create_time     DATETIME     NULL,
    KEY idx_audit_order (order_no)
) ENGINE = InnoDB COMMENT '订单审核记录：独立审核岗的审批留痕';

-- ---------- 2. 用户库：审核岗角色 ----------
USE ml_user;

INSERT INTO sys_role (code, name, remark)
SELECT 'ORDER_AUDIT', '订单审核',
       '独立订单审核岗：只能审核订单（通过/驳回），不能审核本人创建的订单'
WHERE NOT EXISTS (SELECT 1 FROM sys_role WHERE code = 'ORDER_AUDIT');

-- 演示数据：店长兼任审核岗（小店一人多岗，但仍与下单店员分离）
INSERT INTO sys_user_role (user_id, role_id, reason, granted_by, create_time)
SELECT u.id, r.id, '演示数据：店长兼任订单审核岗', 'system', NOW()
FROM sys_user u
JOIN sys_role r ON r.code = 'ORDER_AUDIT'
WHERE u.username IN ('manager01', 'manager02', 'manager03')
  AND NOT EXISTS (
      SELECT 1 FROM sys_user_role x WHERE x.user_id = u.id AND x.role_id = r.id
  );
