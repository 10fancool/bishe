-- =========================================================
-- 商品展示名修复
--
-- 背景：早期数据里 order_item.sku_name / lab_order.sku_name 直接存了 sku_code
-- （如 FRAME-BLON-BJ1234），inventory.sku_name 也有个别行是回填时用错连接字符集
-- 写成的乱码。订单详情、加工单和库存流水都直接读这份冗余名称，必须与主数据对齐。
--
-- 注意：执行本脚本请带 --default-character-set=utf8mb4，否则中文会再次写坏。
-- 可重复执行。
-- =========================================================

-- 订单明细：编码 → 商品名 + 规格
UPDATE ml_trade.order_item oi
JOIN ml_trade.product_sku s ON s.id = oi.sku_id
JOIN ml_trade.product_spu p ON p.id = s.spu_id
SET oi.sku_name = TRIM(CONCAT(p.name, ' ', COALESCE(s.spec, '')))
WHERE oi.sku_name = s.sku_code;

-- 加工单：同步订单明细的展示名
UPDATE ml_trade.lab_order l
JOIN ml_trade.order_item oi ON oi.order_no = l.order_no
SET l.sku_name = oi.sku_name
WHERE l.sku_name <> oi.sku_name;

-- 库存冗余名称：与主数据不一致的一律校正（含历史乱码）
UPDATE ml_inventory.inventory i
JOIN ml_trade.product_sku s ON s.id = i.sku_id
JOIN ml_trade.product_spu p ON p.id = s.spu_id
SET i.sku_name = TRIM(CONCAT(p.name, ' ', COALESCE(s.spec, '')))
WHERE i.sku_name <> TRIM(CONCAT(p.name, ' ', COALESCE(s.spec, '')));
