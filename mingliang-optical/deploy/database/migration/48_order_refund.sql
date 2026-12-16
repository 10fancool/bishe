-- =========================================================
-- 订单退款 / 退货售后
-- 可重复执行
-- =========================================================
USE ml_trade;

CREATE TABLE IF NOT EXISTS order_refund (
    id                    BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_no              VARCHAR(32) NOT NULL,
    member_id             BIGINT NOT NULL,
    store_id              BIGINT NOT NULL,
    type                  VARCHAR(16) NOT NULL COMMENT 'REFUND 退款 / RETURN 退货',
    previous_status       VARCHAR(32) NOT NULL COMMENT '申请前的订单状态，驳回时恢复',
    reason                VARCHAR(500) NOT NULL,
    amount                DECIMAL(10, 2) COMMENT '申请退款金额，默认整单金额',
    status                VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / APPROVED / REJECTED / CANCELLED',
    requested_by_user_id  BIGINT,
    requested_by_name     VARCHAR(64),
    reviewed_by_user_id   BIGINT,
    reviewed_by_name      VARCHAR(64),
    review_remark         VARCHAR(500),
    create_time           DATETIME,
    review_time           DATETIME,
    -- MySQL 没有部分唯一索引：用生成列把「PENDING 才有值」变成唯一键，
    -- 同一订单同时只能有一条待审核；审核结束生成列变 NULL，允许再次申请。
    pending_order_no      VARCHAR(32) GENERATED ALWAYS AS (
        IF(status = 'PENDING', order_no, NULL)
    ) STORED,
    UNIQUE KEY uk_pending_order (pending_order_no),
    KEY idx_order_refund_order (order_no),
    KEY idx_order_refund_store (store_id, status, id),
    KEY idx_order_refund_member (member_id, id)
) ENGINE = InnoDB COMMENT '订单退款/退货申请';
