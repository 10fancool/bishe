-- =========================================================
-- P1 审计留痕：补操作人、门店、角色、结果字段
-- 可重复执行
-- =========================================================

USE ml_user;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE audit_log ADD COLUMN store_id BIGINT NULL COMMENT ''操作时门店'' AFTER trace_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'audit_log' AND COLUMN_NAME = 'store_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE audit_log ADD COLUMN role_code VARCHAR(64) NULL COMMENT ''操作时角色快照'' AFTER store_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'audit_log' AND COLUMN_NAME = 'role_code'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE audit_log ADD COLUMN result VARCHAR(16) NULL COMMENT ''SUCCESS / DENY / FAIL'' AFTER role_code',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'audit_log' AND COLUMN_NAME = 'result'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE point_log ADD COLUMN operator_user_id BIGINT NULL COMMENT ''操作账号'' AFTER biz_no',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'point_log' AND COLUMN_NAME = 'operator_user_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE point_log ADD COLUMN operator_name VARCHAR(64) NULL COMMENT ''操作人'' AFTER operator_user_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_user' AND TABLE_NAME = 'point_log' AND COLUMN_NAME = 'operator_name'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

USE ml_inventory;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE stock_log ADD COLUMN operator_user_id BIGINT NULL COMMENT ''操作账号'' AFTER biz_no',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_inventory' AND TABLE_NAME = 'stock_log' AND COLUMN_NAME = 'operator_user_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE stock_log ADD COLUMN operator_name VARCHAR(64) NULL COMMENT ''操作人'' AFTER operator_user_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_inventory' AND TABLE_NAME = 'stock_log' AND COLUMN_NAME = 'operator_name'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
