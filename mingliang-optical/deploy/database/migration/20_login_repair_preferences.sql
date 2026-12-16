-- =========================================================
-- v1.2 第二批：登录失败限流、在线调修、通知偏好
-- 可重复执行
-- =========================================================

USE ml_user;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE sys_user ADD COLUMN failed_login_count INT NOT NULL DEFAULT 0 COMMENT ''连续登录失败次数'' AFTER session_version',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'sys_user'
      AND COLUMN_NAME = 'failed_login_count'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE sys_user ADD COLUMN login_locked_until DATETIME NULL COMMENT ''短期登录锁定截止时间'' AFTER failed_login_count',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'sys_user'
      AND COLUMN_NAME = 'login_locked_until'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

USE ml_trade;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE repair_order ADD COLUMN operator_user_id BIGINT NULL COMMENT ''经办账号'' AFTER store_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'repair_order'
      AND COLUMN_NAME = 'operator_user_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE repair_order ADD COLUMN operator_name VARCHAR(64) NULL COMMENT ''经办人'' AFTER operator_user_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'repair_order'
      AND COLUMN_NAME = 'operator_name'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE repair_order ADD COLUMN delegation_reason VARCHAR(200) NULL COMMENT ''代客办理依据'' AFTER operator_name',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'repair_order'
      AND COLUMN_NAME = 'delegation_reason'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE repair_order ADD COLUMN request_id VARCHAR(64) NULL COMMENT ''调修提交幂等号'' AFTER delegation_reason',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'repair_order'
      AND COLUMN_NAME = 'request_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'CREATE UNIQUE INDEX uk_repair_request ON repair_order (request_id)',
        'SELECT 1')
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'repair_order'
      AND INDEX_NAME = 'uk_repair_request'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS notify_preference (
    id                           BIGINT PRIMARY KEY AUTO_INCREMENT,
    member_id                    BIGINT NOT NULL,
    marketing_enabled            TINYINT(1) NOT NULL DEFAULT 0,
    appointment_reminder_enabled TINYINT(1) NOT NULL DEFAULT 1,
    create_time                  DATETIME,
    update_time                  DATETIME,
    UNIQUE KEY uk_notify_preference_member (member_id)
) ENGINE = InnoDB COMMENT '顾客通知偏好；交易与安全通知不受营销开关影响';
