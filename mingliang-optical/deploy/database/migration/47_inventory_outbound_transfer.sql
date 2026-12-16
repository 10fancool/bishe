-- =========================================================
-- 库存出库 / 调拨 / 盘点：流水补操作原因
-- 可重复执行
-- =========================================================
USE ml_inventory;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE stock_log ADD COLUMN remark VARCHAR(255) NULL COMMENT ''操作原因（出库/调拨/盘点必填）'' AFTER operator_name',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_inventory' AND TABLE_NAME = 'stock_log' AND COLUMN_NAME = 'remark'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
