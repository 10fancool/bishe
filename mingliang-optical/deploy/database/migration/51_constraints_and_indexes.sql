USE ml_trade;
-- 用对象名检查每次 DDL，支持中断后继续升级。历史记录冲突时让迁移失败，禁止删除业务数据。
DROP PROCEDURE IF EXISTS ml_add_guard;
DELIMITER $$
CREATE PROCEDURE ml_add_guard(IN db_name VARCHAR(64),IN tbl VARCHAR(64),IN obj VARCHAR(64),IN clause_text VARCHAR(1024))
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.statistics s
        WHERE s.table_schema=db_name AND s.table_name=tbl AND s.index_name=obj)
       AND NOT EXISTS (SELECT 1 FROM information_schema.table_constraints c
        WHERE c.table_schema=db_name AND c.table_name=tbl AND c.constraint_name=obj) THEN
        SET @ddl=CONCAT('ALTER TABLE ',db_name,'.',tbl,' ',clause_text);
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$
DELIMITER ;
CALL ml_add_guard('ml_inventory','inventory','ck_stock_balance',
    'MODIFY qty INT NOT NULL DEFAULT 0, MODIFY locked INT NOT NULL DEFAULT 0, MODIFY warn_threshold INT NOT NULL DEFAULT 5, ADD CONSTRAINT ck_stock_balance CHECK(locked>=0 AND legacy_locked>=0 AND locked>=legacy_locked AND qty>=locked AND warn_threshold>=0)');
CALL ml_add_guard('ml_store','schedule_slot','ck_slot_capacity',
    'MODIFY capacity INT NOT NULL DEFAULT 1, MODIFY booked INT NOT NULL DEFAULT 0, ADD CONSTRAINT ck_slot_capacity CHECK(booked>=0 AND capacity>=booked)');
CALL ml_add_guard('ml_store','appointment','uk_active_booking',
    'ADD active_slot_id BIGINT GENERATED ALWAYS AS (IF(status IN (''BOOKED'',''ARRIVED''),slot_id,NULL)) STORED, ADD UNIQUE KEY uk_active_booking(member_id,active_slot_id)');
CALL ml_add_guard('ml_trade','order_item','ck_item_qty',
    'MODIFY qty INT NOT NULL, ADD CONSTRAINT ck_item_qty CHECK(qty>0)');
CALL ml_add_guard('ml_trade','order_main','ck_order_total','ADD CONSTRAINT ck_order_total CHECK(total_amount>=0)');
CALL ml_add_guard('ml_trade','product_sku','ck_price','ADD CONSTRAINT ck_price CHECK(price>=0)');
CALL ml_add_guard('ml_user','member','ck_points','MODIFY points INT NOT NULL DEFAULT 0, ADD CONSTRAINT ck_points CHECK(points>=0)');
CALL ml_add_guard('ml_trade','lab_process_node','uk_lab_seq','ADD UNIQUE KEY uk_lab_seq(lab_no,seq)');
CALL ml_add_guard('ml_trade','lab_order','uk_lab_order_no','ADD UNIQUE KEY uk_lab_order_no(order_no)');
CALL ml_add_guard('ml_inventory','stock_log','idx_stock_audit','ADD INDEX idx_stock_audit(biz_no,sku_id,store_id,id)');
CALL ml_add_guard('ml_store','appointment','idx_member_date','ADD INDEX idx_member_date(member_id,appoint_date)');
CALL ml_add_guard('ml_store','optometry_record','idx_review_queue','ADD INDEX idx_review_queue(store_id,review_status,id)');
CALL ml_add_guard('ml_user','sys_user_session','idx_refresh_hash','ADD INDEX idx_refresh_hash(refresh_token_hash)');
CALL ml_add_guard('ml_trade','member_coupon','idx_member_claims','ADD INDEX idx_member_claims(member_id,template_id)');
CALL ml_add_guard('ml_store','schedule_slot','idx_store_day','ADD INDEX idx_store_day(store_id,work_date,status)');
CALL ml_add_guard('ml_trade','order_main','idx_store_created','ADD INDEX idx_store_created(store_id,create_time,status)');
DROP PROCEDURE ml_add_guard;
INSERT INTO schema_migration(version_no,description) VALUES(51,'Business constraints and reporting indexes')
ON DUPLICATE KEY UPDATE version_no=51;
