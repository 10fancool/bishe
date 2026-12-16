-- =========================================================
-- C2 镜架几何参数：镜圈宽度 A 与鼻梁距 DBL
-- 用于计算最小镜片直径（只能执行一次）
-- =========================================================

USE ml_trade;

ALTER TABLE product_spu
    ADD COLUMN frame_width_a INT NULL COMMENT '镜圈宽度 A(mm)' AFTER image,
    ADD COLUMN frame_bridge_dbl INT NULL COMMENT '鼻梁距 DBL(mm)' AFTER frame_width_a;

UPDATE product_spu SET frame_width_a = 52, frame_bridge_dbl = 18 WHERE name LIKE '暴龙%';
UPDATE product_spu SET frame_width_a = 54, frame_bridge_dbl = 17 WHERE name LIKE '陌森%';
