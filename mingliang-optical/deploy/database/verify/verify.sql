-- Read-only, aggregate reconciliation. Historical discrepancies require individual review.
START TRANSACTION READ ONLY;
SELECT 'versions',GROUP_CONCAT(version_no ORDER BY version_no) FROM ml_trade.schema_migration;
SELECT 'orders / paid / net',COUNT(*),COUNT(pay_time),
       SUM(IF(pay_time IS NOT NULL AND status NOT IN ('CANCELLED','REFUNDED'),total_amount,0))
FROM ml_trade.order_main;
SELECT 'qty / locked / legacy',SUM(qty),SUM(locked),SUM(legacy_locked) FROM ml_inventory.inventory;
SELECT 'member points',SUM(points) FROM ml_user.member;
SELECT 'reservation state',status,COUNT(*),SUM(quantity) FROM ml_inventory.stock_reservation GROUP BY status;

SELECT 'unbalanced inventory',COUNT(*) FROM ml_inventory.inventory i
LEFT JOIN (SELECT store_id,sku_id,SUM(quantity) AS units FROM ml_inventory.stock_reservation
           WHERE status='RESERVED' GROUP BY store_id,sku_id) r
    ON i.store_id=r.store_id AND i.sku_id=r.sku_id
WHERE i.locked<>i.legacy_locked+COALESCE(r.units,0);
SELECT 'unmatched active reservations', COUNT(*) FROM ml_inventory.stock_reservation r
LEFT JOIN ml_trade.order_main o ON r.order_no=o.order_no AND r.store_id=o.store_id
LEFT JOIN ml_inventory.inventory i ON r.sku_id=i.sku_id AND r.store_id=i.store_id
WHERE r.status='RESERVED' AND (o.id IS NULL OR i.id IS NULL OR o.status NOT IN ('PENDING_PAY','PENDING_AUDIT'));
SELECT 'missing reservations / units', COUNT(DISTINCT o.order_no),COALESCE(SUM(d.units),0)
FROM ml_trade.order_main o
JOIN (SELECT order_no,sku_id,SUM(qty) AS units FROM ml_trade.order_item GROUP BY order_no,sku_id) d
    ON d.order_no=o.order_no
LEFT JOIN ml_inventory.stock_reservation r
    ON r.order_no=o.order_no AND r.sku_id=d.sku_id AND r.store_id=o.store_id
    AND r.status='RESERVED' AND r.quantity=d.units
WHERE o.status IN ('PENDING_AUDIT','PENDING_PAY') AND o.pending_action IS NULL AND r.id IS NULL;
SELECT 'pending without task', COUNT(*) FROM ml_trade.order_main o LEFT JOIN ml_trade.business_compensation t
    ON o.order_no=t.biz_no AND o.pending_action=t.task_type AND t.status IN ('PENDING','MANUAL')
WHERE o.pending_action IS NOT NULL AND t.id IS NULL;
SELECT 'unfinished compensation',status,COUNT(*) FROM ml_trade.business_compensation
WHERE status<>'DONE' GROUP BY status;
SELECT 'lab inconsistencies',COUNT(*) FROM ml_trade.order_main o LEFT JOIN ml_trade.lab_order l ON l.order_no=o.order_no
WHERE (o.status IN ('PENDING_LAB','LAB','PENDING_QC') AND NOT(l.status <=> 'PROCESSING'))
   OR (o.status IN ('PENDING_PICKUP','FINISHED') AND NOT(l.status <=> 'DONE'));
SELECT 'slot discrepancies',COUNT(*) FROM ml_store.schedule_slot s
LEFT JOIN (SELECT slot_id,COUNT(*) AS used FROM ml_store.appointment
           WHERE status<>'CANCELLED' GROUP BY slot_id) a ON a.slot_id=s.id
WHERE s.booked<>COALESCE(a.used,0);
SELECT 'future available slots',COUNT(*) FROM ml_store.schedule_slot
WHERE status=1 AND booked<capacity AND TIMESTAMP(work_date,start_time)>NOW();
COMMIT;
