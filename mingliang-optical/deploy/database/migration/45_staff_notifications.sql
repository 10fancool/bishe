-- =========================================================
-- 员工站内通知：在 notify_message 上扩展“门店+角色”目标
-- 可重复执行
-- =========================================================
USE ml_trade;

ALTER TABLE notify_message MODIFY COLUMN member_id BIGINT NULL;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE notify_message ADD COLUMN user_id BIGINT NULL COMMENT ''指定员工账号'' AFTER member_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'notify_message' AND COLUMN_NAME = 'user_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE notify_message ADD COLUMN role_code VARCHAR(64) NULL COMMENT ''目标角色'' AFTER user_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'notify_message' AND COLUMN_NAME = 'role_code'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE notify_message ADD COLUMN store_id BIGINT NULL COMMENT ''目标门店'' AFTER role_code',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'notify_message' AND COLUMN_NAME = 'store_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'CREATE INDEX idx_staff ON notify_message (member_id, store_id, role_code, read_flag)',
        'SELECT 1')
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'notify_message' AND INDEX_NAME = 'idx_staff'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
