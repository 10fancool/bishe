-- Detail drill-down for verify.sql. Identifiers only, no contact or prescription data.
START TRANSACTION READ ONLY;
SELECT store_id,sku_id,qty,locked,legacy_locked FROM ml_inventory.inventory
WHERE legacy_locked>0 ORDER BY store_id,sku_id;

WITH required_units AS (
    SELECT o.order_no,o.status,o.store_id,i.sku_id,SUM(i.qty) AS units
    FROM ml_trade.order_main o JOIN ml_trade.order_item i ON i.order_no=o.order_no
    WHERE o.status IN ('PENDING_AUDIT','PENDING_PAY') AND o.pending_action IS NULL
    GROUP BY o.order_no,o.status,o.store_id,i.sku_id
)
SELECT u.*,i.qty-i.locked AS available,r.status AS reservation_state,r.quantity AS reserved_units,
       (SELECT l.biz_type FROM ml_inventory.stock_log l
        WHERE l.biz_no=u.order_no AND l.sku_id=u.sku_id AND l.store_id=u.store_id
        ORDER BY l.id DESC LIMIT 1) AS latest_movement
FROM required_units u
LEFT JOIN ml_inventory.inventory i ON i.store_id=u.store_id AND i.sku_id=u.sku_id
LEFT JOIN ml_inventory.stock_reservation r ON r.order_no=u.order_no AND r.sku_id=u.sku_id AND r.store_id=u.store_id
WHERE r.id IS NULL OR r.status<>'RESERVED' OR r.quantity<>u.units
ORDER BY u.store_id,u.sku_id,u.order_no;

SELECT o.order_no,o.store_id,o.status AS order_state,l.lab_no,l.status AS lab_state,l.current_seq
FROM ml_trade.order_main o LEFT JOIN ml_trade.lab_order l ON l.order_no=o.order_no
WHERE (o.status IN ('PENDING_LAB','LAB','PENDING_QC') AND NOT(l.status <=> 'PROCESSING'))
   OR (o.status IN ('PENDING_PICKUP','FINISHED') AND NOT(l.status <=> 'DONE'))
ORDER BY o.store_id,o.order_no;

SELECT s.store_id,s.id AS slot_id,s.work_date,s.capacity,s.booked,COALESCE(a.used,0) AS recorded
FROM ml_store.schedule_slot s
LEFT JOIN (SELECT slot_id,COUNT(*) AS used FROM ml_store.appointment
           WHERE status<>'CANCELLED' GROUP BY slot_id) a ON a.slot_id=s.id
WHERE s.booked<>COALESCE(a.used,0)
ORDER BY s.work_date,s.id;

SELECT id,biz_no,task_type,status,retry_count,next_retry_time
FROM ml_trade.business_compensation WHERE status<>'DONE' ORDER BY id;
COMMIT;
