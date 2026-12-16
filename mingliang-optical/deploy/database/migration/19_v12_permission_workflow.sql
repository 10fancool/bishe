-- =========================================================
-- v1.2 需求对齐：实时授权、代操作留痕、预约改期、
-- 验光草稿/版本冲突、通知去重
-- 可重复执行
-- =========================================================

-- ---------- 用户库：会话撤销与临时授权 ----------
USE ml_user;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE sys_user ADD COLUMN session_version INT NOT NULL DEFAULT 0 COMMENT ''会话版本，用于强制下线'' AFTER status',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'session_version'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE sys_user_role ADD COLUMN expire_at DATETIME NULL COMMENT ''临时授权到期时间''',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'sys_user_role' AND COLUMN_NAME = 'expire_at'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE sys_user_role ADD COLUMN reason VARCHAR(200) NULL COMMENT ''授权依据''',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'sys_user_role' AND COLUMN_NAME = 'reason'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE sys_user_role ADD COLUMN granted_by VARCHAR(64) NULL COMMENT ''授权人''',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'sys_user_role' AND COLUMN_NAME = 'granted_by'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE sys_user_role ADD COLUMN create_time DATETIME NULL',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'sys_user_role' AND COLUMN_NAME = 'create_time'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'CREATE INDEX idx_user_role_expire ON sys_user_role (user_id, expire_at)',
        'SELECT 1')
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'sys_user_role' AND INDEX_NAME = 'idx_user_role_expire'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 店长和总部运营需要进入账号与临时授权页，但不取得系统账号启停权限。
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM sys_role r
JOIN sys_menu m ON m.id = 11
WHERE r.code IN ('STORE_MGR', 'HQ_OPS')
  AND NOT EXISTS (
      SELECT 1 FROM sys_role_menu x WHERE x.role_id = r.id AND x.menu_id = m.id
  );

-- ---------- 门店库：预约经办人、改期记录、验光草稿版本 ----------
USE ml_store;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE appointment ADD COLUMN operator_user_id BIGINT NULL COMMENT ''经办账号''',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'appointment' AND COLUMN_NAME = 'operator_user_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE appointment ADD COLUMN operator_name VARCHAR(64) NULL COMMENT ''经办人姓名/账号''',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'appointment' AND COLUMN_NAME = 'operator_name'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE appointment ADD COLUMN delegation_reason VARCHAR(200) NULL COMMENT ''代客办理依据''',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'appointment' AND COLUMN_NAME = 'delegation_reason'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE appointment ADD COLUMN request_id VARCHAR(64) NULL COMMENT ''预约幂等请求号''',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'appointment' AND COLUMN_NAME = 'request_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE appointment ADD COLUMN version INT NOT NULL DEFAULT 0 COMMENT ''乐观锁版本''',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'appointment' AND COLUMN_NAME = 'version'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE appointment ADD COLUMN update_time DATETIME NULL',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'appointment' AND COLUMN_NAME = 'update_time'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'CREATE UNIQUE INDEX uk_appointment_request ON appointment (request_id)',
        'SELECT 1')
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'appointment'
      AND INDEX_NAME = 'uk_appointment_request'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS appointment_change (
    id               BIGINT PRIMARY KEY AUTO_INCREMENT,
    appointment_id   BIGINT NOT NULL,
    appointment_no   VARCHAR(32) NOT NULL,
    member_id        BIGINT NOT NULL,
    store_id         BIGINT NOT NULL,
    from_slot_id     BIGINT,
    from_date        DATE,
    from_start_time  TIME,
    to_slot_id       BIGINT,
    to_date          DATE,
    to_start_time    TIME,
    change_type      VARCHAR(16) NOT NULL COMMENT 'RESCHEDULE / CANCEL',
    reason           VARCHAR(200),
    operator_user_id BIGINT,
    operator_name    VARCHAR(64),
    create_time      DATETIME,
    KEY idx_appointment_id (appointment_id),
    KEY idx_member_time (member_id, create_time)
) ENGINE = InnoDB COMMENT '预约改期与取消历史';

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE optometry_record ADD COLUMN form_status VARCHAR(16) NOT NULL DEFAULT ''SUBMITTED'' COMMENT ''DRAFT / SUBMITTED''',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'optometry_record' AND COLUMN_NAME = 'form_status'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE optometry_record ADD COLUMN version INT NOT NULL DEFAULT 1 COMMENT ''草稿乐观锁版本''',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'optometry_record' AND COLUMN_NAME = 'version'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE optometry_record ADD COLUMN owner_user_id BIGINT NULL COMMENT ''草稿归属账号''',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'optometry_record' AND COLUMN_NAME = 'owner_user_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE optometry_record ADD COLUMN owner_name VARCHAR(64) NULL',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'optometry_record' AND COLUMN_NAME = 'owner_name'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE optometry_record ADD COLUMN last_modified_by VARCHAR(64) NULL',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'optometry_record' AND COLUMN_NAME = 'last_modified_by'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE optometry_record ADD COLUMN update_time DATETIME NULL',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'optometry_record' AND COLUMN_NAME = 'update_time'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE optometry_record ADD COLUMN supersedes_id BIGINT NULL COMMENT ''被更正的原始验光单''',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'optometry_record' AND COLUMN_NAME = 'supersedes_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE optometry_record ADD COLUMN correction_reason VARCHAR(200) NULL',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'optometry_record' AND COLUMN_NAME = 'correction_reason'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'CREATE INDEX idx_optometry_owner_status ON optometry_record (owner_user_id, form_status)',
        'SELECT 1')
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'optometry_record'
      AND INDEX_NAME = 'idx_optometry_owner_status'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'CREATE INDEX idx_optometry_supersedes ON optometry_record (supersedes_id)',
        'SELECT 1')
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'optometry_record'
      AND INDEX_NAME = 'idx_optometry_supersedes'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------- 交易库：订单经办人、通知去重 ----------
USE ml_trade;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE order_main ADD COLUMN operator_user_id BIGINT NULL COMMENT ''订单经办账号'' AFTER member_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'order_main' AND COLUMN_NAME = 'operator_user_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE order_main ADD COLUMN operator_name VARCHAR(64) NULL COMMENT ''订单经办人'' AFTER operator_user_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'order_main' AND COLUMN_NAME = 'operator_name'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE order_main ADD COLUMN delegation_reason VARCHAR(200) NULL COMMENT ''代客办理依据'' AFTER operator_name',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'order_main' AND COLUMN_NAME = 'delegation_reason'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE notify_message ADD COLUMN dedupe_key VARCHAR(255) NULL COMMENT ''事件幂等键''',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'notify_message' AND COLUMN_NAME = 'dedupe_key'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'CREATE UNIQUE INDEX uk_notify_dedupe ON notify_message (dedupe_key)',
        'SELECT 1')
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'notify_message'
      AND INDEX_NAME = 'uk_notify_dedupe'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
