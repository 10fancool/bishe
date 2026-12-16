-- 增量升级，先停旧版本定时任务。保留历史订单、积分和库存流水。
USE ml_trade;

CREATE TABLE IF NOT EXISTS schema_migration (
    version_no INT PRIMARY KEY,
    description VARCHAR(120) NOT NULL,
    installed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS business_compensation (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    biz_no VARCHAR(64) NOT NULL,
    task_type VARCHAR(32) NOT NULL,
    request_data JSON NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    retry_count INT NOT NULL DEFAULT 0,
    next_retry_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    error_message VARCHAR(400),
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_order_task(biz_no,task_type),
    KEY idx_task_due(status,next_retry_time,id)
) ENGINE=InnoDB;

DROP PROCEDURE IF EXISTS ml_order_upgrade;
DELIMITER $$
CREATE PROCEDURE ml_order_upgrade()
BEGIN
    IF NOT EXISTS(SELECT 1 FROM information_schema.columns
        WHERE table_schema='ml_trade' AND table_name='order_main' AND column_name='pay_deadline') THEN
        ALTER TABLE order_main
            ADD audit_time DATETIME,
            ADD pay_deadline DATETIME,
            ADD cancel_time DATETIME,
            ADD cancel_reason VARCHAR(500),
            ADD finish_time DATETIME,
            ADD arrived_time DATETIME,
            ADD pending_action VARCHAR(20),
            ADD version INT NOT NULL DEFAULT 0,
            ADD update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
            ADD KEY idx_payment_due(status,pending_action,pay_deadline),
            ADD KEY idx_payment_time(pay_time),
            ADD KEY idx_store_payment(store_id,pay_time),
            ADD KEY idx_pickup_due(status,arrived_time);
    END IF;
    IF NOT EXISTS(SELECT 1 FROM information_schema.columns
        WHERE table_schema='ml_inventory' AND table_name='inventory' AND column_name='legacy_locked') THEN
        ALTER TABLE ml_inventory.inventory ADD legacy_locked INT NOT NULL DEFAULT 0
            COMMENT '升级时无法归属到订单的原始占用，仅对账后人工调整';
    END IF;
END$$
DELIMITER ;
CALL ml_order_upgrade();
DROP PROCEDURE ml_order_upgrade;

USE ml_inventory;
CREATE TABLE IF NOT EXISTS stock_reservation (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reservation_no CHAR(36) NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    store_id BIGINT NOT NULL,
    sku_id BIGINT NOT NULL,
    quantity INT NOT NULL,
    status VARCHAR(16) NOT NULL,
    expire_time DATETIME,
    version INT NOT NULL DEFAULT 0,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_reservation_no(reservation_no),
    UNIQUE KEY uk_order_sku(order_no,store_id,sku_id),
    KEY idx_check_due(status,expire_time),
    KEY idx_stock_scope(store_id,sku_id,status),
    CONSTRAINT ck_reserve_qty CHECK(quantity>0),
    CONSTRAINT ck_reserve_status CHECK(status IN ('RESERVED','CONFIRMED','RELEASED','RETURNED'))
) ENGINE=InnoDB;

USE ml_trade;
DROP PROCEDURE IF EXISTS ml_backfill_reservations;
DELIMITER $$
CREATE PROCEDURE ml_backfill_reservations()
BEGIN
    DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;
    START TRANSACTION;
    IF NOT EXISTS(SELECT 1 FROM schema_migration WHERE version_no=50) THEN
        INSERT INTO schema_migration(version_no,description) VALUES(50,'Order deadlines, durable tasks and stock reservations');
        UPDATE order_main o
        LEFT JOIN (SELECT order_no, MAX(create_time) t FROM order_audit WHERE action='PASS' GROUP BY order_no) a
            ON a.order_no=o.order_no
        SET o.audit_time=a.t,
            o.pay_deadline=IF(o.status='PENDING_PAY',DATE_ADD(COALESCE(a.t,NOW()),INTERVAL 30 MINUTE),NULL),
            o.finish_time=o.pickup_time
        WHERE a.t IS NOT NULL OR o.status='PENDING_PAY' OR o.pickup_time IS NOT NULL;
        UPDATE order_main o JOIN (SELECT order_no,MAX(create_time) t FROM order_event
            WHERE to_status='PENDING_PICKUP' GROUP BY order_no) e ON e.order_no=o.order_no
            SET o.arrived_time=e.t;

        -- 已支付订单建立退货依据，不改现有库存。未支付订单只认最后一笔有效 LOCK 且总量足够的组。
        INSERT INTO ml_inventory.stock_reservation(reservation_no,order_no,store_id,sku_id,quantity,status,expire_time)
        SELECT UUID(),o.order_no,o.store_id,d.sku_id,SUM(d.qty),'CONFIRMED',NULL
        FROM order_main o JOIN order_item d ON o.order_no=d.order_no
        WHERE o.pay_time IS NOT NULL AND o.status NOT IN ('CANCELLED','REFUNDED','PENDING_AUDIT','PENDING_PAY')
        GROUP BY o.order_no,o.store_id,d.sku_id;

        INSERT INTO ml_inventory.stock_reservation(reservation_no,order_no,store_id,sku_id,quantity,status,expire_time)
        WITH pending AS (
            SELECT o.order_no,o.store_id,d.sku_id,SUM(d.qty) units
            FROM order_main o JOIN order_item d ON o.order_no=d.order_no
            WHERE o.status IN ('PENDING_AUDIT','PENDING_PAY') GROUP BY o.order_no,o.store_id,d.sku_id
        ), proven AS (
            SELECT p.*,SUM(p.units) OVER(PARTITION BY p.store_id,p.sku_id) needed
            FROM pending p JOIN ml_inventory.stock_log l ON l.biz_no=p.order_no AND l.sku_id=p.sku_id AND l.store_id=p.store_id
            WHERE l.biz_type='LOCK' AND l.change_qty=p.units AND l.id=(
                SELECT MAX(x.id) FROM ml_inventory.stock_log x
                WHERE x.biz_no=p.order_no AND x.sku_id=p.sku_id AND x.store_id=p.store_id)
        )
        SELECT UUID(),p.order_no,p.store_id,p.sku_id,p.units,'RESERVED',NOW()+INTERVAL 2 HOUR
        FROM proven p JOIN ml_inventory.inventory i ON i.store_id=p.store_id AND i.sku_id=p.sku_id
        WHERE i.locked>=p.needed;
        UPDATE ml_inventory.inventory i LEFT JOIN (
            SELECT store_id,sku_id,SUM(quantity) units FROM ml_inventory.stock_reservation
            WHERE status='RESERVED' GROUP BY store_id,sku_id
        ) r ON r.store_id=i.store_id AND r.sku_id=i.sku_id
        SET i.legacy_locked=i.locked-COALESCE(r.units,0);
    END IF;
    COMMIT;
END$$
DELIMITER ;
CALL ml_backfill_reservations();
DROP PROCEDURE ml_backfill_reservations;
