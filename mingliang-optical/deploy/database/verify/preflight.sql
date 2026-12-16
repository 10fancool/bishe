-- Any returned row blocks the upgrade. Never repair historical values implicitly.
SELECT 'inventory' AS rule_name, COUNT(*) AS conflicts FROM ml_inventory.inventory
WHERE qty IS NULL OR locked IS NULL OR warn_threshold IS NULL OR locked<0 OR qty<locked OR warn_threshold<0
HAVING COUNT(*)>0
UNION ALL SELECT 'member.points', COUNT(*) FROM ml_user.member WHERE points IS NULL OR points<0 HAVING COUNT(*)>0
UNION ALL SELECT 'item.qty', COUNT(*) FROM ml_trade.order_item WHERE qty IS NULL OR qty<=0 HAVING COUNT(*)>0
UNION ALL SELECT 'order.total', COUNT(*) FROM ml_trade.order_main WHERE total_amount<0 HAVING COUNT(*)>0
UNION ALL SELECT 'sku.price', COUNT(*) FROM ml_trade.product_sku WHERE price<0 HAVING COUNT(*)>0
UNION ALL SELECT 'slot.capacity', COUNT(*) FROM ml_store.schedule_slot
WHERE booked IS NULL OR capacity IS NULL OR booked<0 OR booked>capacity HAVING COUNT(*)>0
UNION ALL SELECT 'appointment.active', COUNT(*) FROM (
    SELECT member_id,slot_id FROM ml_store.appointment WHERE status IN ('BOOKED','ARRIVED')
    GROUP BY member_id,slot_id HAVING COUNT(*)>1
) d HAVING COUNT(*)>0
UNION ALL SELECT 'lab.order', COUNT(*) FROM (
    SELECT order_no FROM ml_trade.lab_order GROUP BY order_no HAVING COUNT(*)>1
) d HAVING COUNT(*)>0
UNION ALL SELECT 'lab.node', COUNT(*) FROM (
    SELECT lab_no,seq FROM ml_trade.lab_process_node GROUP BY lab_no,seq HAVING COUNT(*)>1
) d HAVING COUNT(*)>0;
