-- =========================================================
-- 库存展示名回填：以商品主数据为准
-- inventory.sku_name 是冗余字段，历史数据可能停留在改名前的旧值；
-- 41 之后商品改名会自动同步，这里先把存量差异一次性校正。
-- =========================================================
UPDATE ml_inventory.inventory i
JOIN ml_trade.product_sku s ON s.id = i.sku_id
JOIN ml_trade.product_spu p ON p.id = s.spu_id
SET i.sku_name = TRIM(CONCAT(p.name, ' ', COALESCE(s.spec, '')))
WHERE i.sku_name <> TRIM(CONCAT(p.name, ' ', COALESCE(s.spec, '')));
