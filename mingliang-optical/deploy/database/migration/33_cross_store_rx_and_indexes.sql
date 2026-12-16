-- 跨店处方限时授权与高频查询索引；可重复执行。
USE ml_store;

CREATE TABLE IF NOT EXISTS rx_share_grant (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    grant_code CHAR(10) NOT NULL COMMENT '顾客出示的10位调阅码',
    record_id BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    source_store_id BIGINT NOT NULL,
    target_store_id BIGINT NULL,
    target_user_id BIGINT NULL,
    expires_at DATETIME NOT NULL,
    used_at DATETIME NULL,
    create_time DATETIME NOT NULL,
    UNIQUE KEY uk_rx_share_code (grant_code),
    KEY idx_rx_share_access (record_id, target_store_id, target_user_id, expires_at),
    KEY idx_rx_share_member (member_id)
) ENGINE=InnoDB COMMENT='跨店处方限时只读调阅授权';

DROP PROCEDURE IF EXISTS ml_add_index;
DELIMITER $$
CREATE PROCEDURE ml_add_index(IN table_name VARCHAR(64), IN index_name VARCHAR(64), IN index_columns VARCHAR(255))
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.statistics s
        WHERE s.table_schema = DATABASE() AND s.table_name = table_name AND s.index_name = index_name
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', table_name, '` ADD INDEX `', index_name, '` (', index_columns, ')');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$
DELIMITER ;
CALL ml_add_index('appointment', 'idx_appointment_store_date_status', '`store_id`, `appoint_date`, `status`');
CALL ml_add_index('schedule_slot', 'idx_slot_optometrist_date_status', '`optometrist_id`, `work_date`, `status`');
DROP PROCEDURE ml_add_index;

USE ml_inventory;
DROP PROCEDURE IF EXISTS ml_add_index;
DELIMITER $$
CREATE PROCEDURE ml_add_index(IN table_name VARCHAR(64), IN index_name VARCHAR(64), IN index_columns VARCHAR(255))
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.statistics s
        WHERE s.table_schema = DATABASE() AND s.table_name = table_name AND s.index_name = index_name
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', table_name, '` ADD INDEX `', index_name, '` (', index_columns, ')');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$
DELIMITER ;
CALL ml_add_index('stock_log', 'idx_stock_log_store_id', '`store_id`, `id`');
CALL ml_add_index('stock_log', 'idx_stock_log_sku_store', '`sku_id`, `store_id`, `id`');
DROP PROCEDURE ml_add_index;

USE ml_trade;
DROP PROCEDURE IF EXISTS ml_add_index;
DELIMITER $$
CREATE PROCEDURE ml_add_index(IN table_name VARCHAR(64), IN index_name VARCHAR(64), IN index_columns VARCHAR(255))
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.statistics s
        WHERE s.table_schema = DATABASE() AND s.table_name = table_name AND s.index_name = index_name
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', table_name, '` ADD INDEX `', index_name, '` (', index_columns, ')');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$
DELIMITER ;
CALL ml_add_index('order_item', 'idx_order_item_sku', '`sku_id`');
CALL ml_add_index('order_main', 'idx_order_member_id', '`member_id`, `id`');
DROP PROCEDURE ml_add_index;

UPDATE product_spu SET image = '/api/trade/images/frame-titanium.jpg' WHERE id = 1;
UPDATE product_spu SET image = '/api/trade/images/frame-tr90.jpg' WHERE id = 2;
UPDATE product_spu SET image = '/api/trade/images/lens-essilor.jpg' WHERE id = 3;
UPDATE product_spu SET image = '/api/trade/images/lens-zeiss.jpg' WHERE id = 4;
UPDATE product_spu SET image = '/api/trade/images/lens-mingyue.jpg' WHERE id = 5;
