-- 历史数据对账修复 V53
-- 依据：evidence/data-reconciliation-20261215.json（修复前只读快照）
-- 范围：
--   1) 52 笔历史测试/演示待审核订单缺有效库存预占：取消并记录订单事件；
--   2) 7 件无法归属订单的历史锁定：释放并写入库存流水；
--   3) 2 笔订单与加工单状态不一致：补加工单 / 同步为待取镜；
--   4) 3 个历史号源已占数大于有效预约数：按有效预约回填。
-- 可重复执行：版本 53 登记后不再重复修改；各步骤也带条件保护。
USE ml_trade;

-- 3.0 库存对账异常待处理记录：定时对账把不一致项落库，处理后可追溯。
CREATE TABLE IF NOT EXISTS ml_inventory.stock_reconciliation_issue (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    issue_key VARCHAR(160) NOT NULL,
    issue_type VARCHAR(32) NOT NULL,
    store_id BIGINT NULL,
    sku_id BIGINT NULL,
    order_no VARCHAR(64) NULL,
    detail VARCHAR(500) NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    first_seen_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    last_seen_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    resolved_at DATETIME(3) NULL,
    UNIQUE KEY uk_issue_key (issue_key),
    KEY idx_issue_status (status, store_id, id)
) ENGINE=InnoDB;

-- 3.1 统一补偿任务表字段：补充业务类型，与任务类型区分。
SET @has_biz_type = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = 'ml_trade' AND table_name = 'business_compensation'
      AND column_name = 'biz_type'
);
SET @biz_type_ddl = IF(@has_biz_type = 0,
    'ALTER TABLE ml_trade.business_compensation ADD COLUMN biz_type VARCHAR(32) NOT NULL DEFAULT ''ORDER'' COMMENT ''业务类型'' AFTER task_type',
    'SELECT 1');
PREPARE biz_type_stmt FROM @biz_type_ddl;
EXECUTE biz_type_stmt;
DEALLOCATE PREPARE biz_type_stmt;
UPDATE ml_trade.business_compensation
SET biz_type = IF(task_type = 'REFUND', 'REFUND', 'ORDER')
WHERE biz_type = 'ORDER' AND task_type = 'REFUND';

-- 3.2 预约来源：记录经智能顾问确认提交的预约，用于统计预约转化。
SET @has_source = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = 'ml_store' AND table_name = 'appointment'
      AND column_name = 'source'
);
SET @source_ddl = IF(@has_source = 0,
    'ALTER TABLE ml_store.appointment ADD COLUMN source VARCHAR(16) NULL COMMENT ''预约来源：AGENT 等'' AFTER request_id',
    'SELECT 1');
PREPARE source_stmt FROM @source_ddl;
EXECUTE source_stmt;
DEALLOCATE PREPARE source_stmt;

DROP PROCEDURE IF EXISTS ml_reconcile_53;
DELIMITER $$
CREATE PROCEDURE ml_reconcile_53()
BEGIN
    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        RESIGNAL;
    END;

    START TRANSACTION;
    IF NOT EXISTS (SELECT 1 FROM ml_trade.schema_migration WHERE version_no = 53) THEN
        -- 1. 演示/历史测试订单：已确认无有效预占，取消并保留订单事件。
        DROP TEMPORARY TABLE IF EXISTS tmp_reconcile_orders_53;
        CREATE TEMPORARY TABLE tmp_reconcile_orders_53 (
            order_no VARCHAR(64) PRIMARY KEY
        );
        INSERT INTO tmp_reconcile_orders_53(order_no)
        SELECT o.order_no
        FROM ml_trade.order_main o
        WHERE o.status = 'PENDING_AUDIT'
          AND o.pending_action IS NULL
          AND o.order_no IN (
            'MO20261116100306','MO20261116102995','MO20261116105087','MO20261116155646',
            'MO20261116165825','MO20261116192684','MO20261116221973','MO20261116240892',
            'MO20261116262169','MO20261116265497','MO20261116272271','MO20261116279464',
            'MO20261116328615','MO20261116329794','MO20261116347862','MO20261116353062',
            'MO20261116385762','MO20261116412932','MO20261116414554','MO20261116457950',
            'MO20261116479741','MO20261116525499','MO20261116540548','MO20261116548521',
            'MO20261116570085','MO20261116585071','MO20261116586096','MO20261116613652',
            'MO20261116621859','MO20261116631093','MO20261116637570','MO20261116679131',
            'MO20261116702777','MO20261116790690','MO20261116816666','MO20261116817714',
            'MO20261116828394','MO20261116847608','MO20261116850438','MO20261116858311',
            'MO20261116965083','MO20261116980529','MO20261116980569','MO20261116990576',
            'MO20261203435399','MO20261203966122','MO20261207164420','MO20261207696678',
            'MO20261207698071','MO20261207808020','MO20261207820618','MO20261207915923'
          )
          AND NOT EXISTS (
            SELECT 1
            FROM ml_trade.order_item i
            JOIN ml_inventory.stock_reservation r
              ON r.order_no = i.order_no AND r.sku_id = i.sku_id
             AND r.store_id = o.store_id AND r.status = 'RESERVED' AND r.quantity = i.qty
            WHERE i.order_no = o.order_no
          )
          AND NOT EXISTS (
            SELECT 1 FROM ml_trade.business_compensation c
            WHERE c.biz_no = o.order_no AND c.status IN ('PENDING','MANUAL')
          );

        INSERT INTO ml_trade.order_event(order_no,from_status,to_status,operator,remark,create_time)
        SELECT order_no,'PENDING_AUDIT','CANCELLED','reconcile-53',
               '历史对账 V53：演示/测试订单且无有效库存预占，依据差异清单清理',NOW()
        FROM tmp_reconcile_orders_53;

        UPDATE ml_trade.order_main o
        JOIN tmp_reconcile_orders_53 t ON t.order_no = o.order_no
        SET o.status = 'CANCELLED',
            o.cancel_time = NOW(),
            o.cancel_reason = '历史对账 V53：演示/测试订单且无有效库存预占，依据 evidence/data-reconciliation-20261215.json 清理',
            o.version = o.version + 1
        WHERE o.status = 'PENDING_AUDIT' AND o.pending_action IS NULL;

        -- 2. 无主历史锁定释放，并写入可追溯流水。
        INSERT INTO ml_inventory.stock_log(
            sku_id,store_id,biz_type,biz_no,operator_user_id,operator_name,remark,
            change_qty,before_qty,after_qty,create_time)
        SELECT i.sku_id,i.store_id,'RELEASE',
               CONCAT('RECONCILE53-',i.store_id,'-',i.sku_id),
               NULL,'reconcile-53','历史对账 V53：释放无主历史锁定',
               i.legacy_locked,i.locked,i.locked - i.legacy_locked,NOW()
        FROM ml_inventory.inventory i
        WHERE i.legacy_locked > 0;

        UPDATE ml_inventory.inventory
        SET locked = locked - legacy_locked, legacy_locked = 0
        WHERE legacy_locked > 0;

        -- 3. 订单处于 LAB 但缺加工单：补建处理中加工单及六道工序。
        INSERT INTO ml_trade.lab_order(
            lab_no,order_no,store_id,member_id,sku_name,lens_type,
            current_seq,status,expect_time,create_time)
        SELECT CONCAT('LB53',o.id),o.order_no,o.store_id,o.member_id,
               (SELECT i.sku_name FROM ml_trade.order_item i
                WHERE i.order_no = o.order_no ORDER BY i.id LIMIT 1),
               o.lens_type,0,'PROCESSING',o.expect_time,COALESCE(o.pay_time,NOW())
        FROM ml_trade.order_main o
        WHERE o.order_no = 'MO20261105178804'
          AND NOT EXISTS (SELECT 1 FROM ml_trade.lab_order l WHERE l.order_no = o.order_no);

        INSERT INTO ml_trade.lab_process_node(
            lab_no,node_code,node_name,seq,status,operator,remark,finish_time)
        SELECT l.lab_no,n.node_code,n.node_name,n.seq,'PENDING',NULL,NULL,NULL
        FROM ml_trade.lab_order l
        JOIN (
            SELECT 'PICK_LENS' AS node_code,'选片' AS node_name,1 AS seq
            UNION ALL SELECT 'EDGE','磨边',2
            UNION ALL SELECT 'ASSEMBLE','装配',3
            UNION ALL SELECT 'QC','质检',4
            UNION ALL SELECT 'PACK','包装',5
            UNION ALL SELECT 'ARRIVE','到店',6
        ) n
        WHERE l.order_no = 'MO20261105178804'
          AND NOT EXISTS (
            SELECT 1 FROM ml_trade.lab_process_node p
            WHERE p.lab_no = l.lab_no AND p.seq = n.seq
          );

        -- 4. 加工单已完成但订单仍待加工：同步为待取镜。
        INSERT INTO ml_trade.order_event(order_no,from_status,to_status,operator,remark,create_time)
        SELECT o.order_no,o.status,'PENDING_PICKUP','reconcile-53',
               '历史对账 V53：加工单已完成，订单同步为待取镜',NOW()
        FROM ml_trade.order_main o
        JOIN ml_trade.lab_order l ON l.order_no = o.order_no
        WHERE o.order_no = 'MO20261105364579'
          AND o.status = 'PENDING_LAB' AND l.status = 'DONE';

        UPDATE ml_trade.order_main o
        JOIN ml_trade.lab_order l ON l.order_no = o.order_no
        SET o.status = 'PENDING_PICKUP',
            o.arrived_time = COALESCE(
                (SELECT MAX(n.finish_time) FROM ml_trade.lab_process_node n
                 WHERE n.lab_no = l.lab_no AND n.status = 'DONE'),
                o.arrived_time, NOW()),
            o.version = o.version + 1
        WHERE o.order_no = 'MO20261105364579'
          AND o.status = 'PENDING_LAB' AND l.status = 'DONE';

        -- 5. 历史号源已占数与有效预约数不一致（仅过去时段）。
        UPDATE ml_store.schedule_slot s
        LEFT JOIN (
            SELECT slot_id,COUNT(*) AS used FROM ml_store.appointment
            WHERE status <> 'CANCELLED' GROUP BY slot_id
        ) a ON a.slot_id = s.id
        SET s.booked = COALESCE(a.used,0)
        WHERE s.id IN (1,4,24) AND s.booked <> COALESCE(a.used,0);

        INSERT INTO ml_trade.schema_migration(version_no,description)
        VALUES (53,'Reconcile historical demo/test pending orders, orphan locks, lab and slot differences')
        ON DUPLICATE KEY UPDATE version_no = 53;
    END IF;
    COMMIT;
END$$
DELIMITER ;
CALL ml_reconcile_53();
DROP PROCEDURE ml_reconcile_53;
