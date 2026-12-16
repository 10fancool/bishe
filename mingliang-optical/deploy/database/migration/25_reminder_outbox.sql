-- =========================================================
-- v1.2 第七批：预约/复查提醒与通知失败重试
-- =========================================================

USE ml_trade;

CREATE TABLE IF NOT EXISTS notify_outbox (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    member_id   BIGINT NOT NULL,
    title       VARCHAR(128) NOT NULL,
    content     VARCHAR(500),
    type        VARCHAR(32),
    biz_no      VARCHAR(64),
    dedupe_key  VARCHAR(255) NOT NULL,
    status      VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    retry_count INT NOT NULL DEFAULT 0,
    next_retry  DATETIME,
    last_error  VARCHAR(200),
    create_time DATETIME,
    update_time DATETIME,
    UNIQUE KEY uk_outbox_dedupe (dedupe_key),
    KEY idx_outbox_retry (status, next_retry)
) ENGINE = InnoDB COMMENT '通知发送失败待重试队列';
