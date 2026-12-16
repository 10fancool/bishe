-- =========================================================
-- 镜架补框高 B：最小镜片直径需要「有效直径 ED」，而 ED 来自框型对角，
-- 仅凭镜圈宽度 A 会系统性算小，导致实际加工崩边。
--
-- 行业常用近似：ED ≈ √(A² + B²)（矩形近似），B 为框高。
-- 因此需要补录 B。ED 本身不落库，由 A、B 计算得出，避免两处数据打架。
--
-- 本脚本可重复执行。
-- =========================================================

USE ml_trade;

SET @has_b := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'product_spu' AND COLUMN_NAME = 'frame_height_b'
);

SET @ddl := IF(@has_b = 0,
    'ALTER TABLE product_spu
        ADD COLUMN frame_height_b INT NULL COMMENT ''镜架专用：框高 B(mm)，用于近似计算有效直径 ED'' AFTER frame_bridge_dbl',
    'DO 0');

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 给现有演示镜架补一个合理框高，避免接口返回"无法计算"
UPDATE product_spu SET frame_height_b = 42 WHERE category = 'FRAME' AND frame_height_b IS NULL AND frame_width_a = 52;
UPDATE product_spu SET frame_height_b = 40 WHERE category = 'FRAME' AND frame_height_b IS NULL AND frame_width_a = 54;
