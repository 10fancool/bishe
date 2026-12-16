USE ml_inventory;

DROP PROCEDURE IF EXISTS ml_add_inventory_column;
DELIMITER $$
CREATE PROCEDURE ml_add_inventory_column()
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns c
        WHERE c.table_schema = DATABASE() AND c.table_name = 'inventory' AND c.column_name = 'warn_threshold'
    ) THEN
        ALTER TABLE inventory ADD COLUMN warn_threshold INT NOT NULL DEFAULT 5 COMMENT '库存紧张预警阈值' AFTER locked;
    END IF;
END$$
DELIMITER ;
CALL ml_add_inventory_column();
DROP PROCEDURE ml_add_inventory_column;

UPDATE inventory SET warn_threshold = 5 WHERE warn_threshold IS NULL;
