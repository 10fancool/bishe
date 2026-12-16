-- =========================================================
-- v1.2 第四批：管理员限时敏感访问申请与审批
-- =========================================================

USE ml_user;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE sys_resource_grant ADD COLUMN source_request_id BIGINT NULL COMMENT ''来源支持工单'' AFTER store_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'sys_resource_grant'
      AND COLUMN_NAME = 'source_request_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'CREATE INDEX idx_grant_source_request ON sys_resource_grant (source_request_id)',
        'SELECT 1')
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'sys_resource_grant'
      AND INDEX_NAME = 'idx_grant_source_request'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS sensitive_access_request (
    id                 BIGINT PRIMARY KEY AUTO_INCREMENT,
    requester_user_id  BIGINT NOT NULL,
    requester_name     VARCHAR(64),
    target_type        VARCHAR(32) NOT NULL,
    target_id          BIGINT NOT NULL,
    store_id           BIGINT NOT NULL,
    ticket_no          VARCHAR(64) NOT NULL,
    reason             VARCHAR(300) NOT NULL,
    requested_minutes  INT NOT NULL,
    status             VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    approver_user_id   BIGINT,
    approver_name      VARCHAR(64),
    approve_comment    VARCHAR(300),
    approve_time       DATETIME,
    expire_at          DATETIME,
    create_time        DATETIME,
    KEY idx_request_status_store (status, store_id),
    KEY idx_request_requester (requester_user_id),
    KEY idx_request_target (target_type, target_id)
) ENGINE = InnoDB COMMENT '敏感数据限时访问申请';

USE ml_store;

CREATE TABLE IF NOT EXISTS sensitive_access_log (
    id            BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id       BIGINT,
    username      VARCHAR(64),
    resource_type VARCHAR(32),
    resource_id   BIGINT,
    store_id      BIGINT,
    purpose       VARCHAR(128),
    create_time   DATETIME,
    KEY idx_access_resource (resource_type, resource_id),
    KEY idx_access_user_time (user_id, create_time)
) ENGINE = InnoDB COMMENT '敏感健康数据实际访问日志';
