-- =========================================================
-- C4 镜架卖点字段：材质、框型、适合脸型、重量
--
-- 目的：Agent 讲解「这副框适合我吗」时，必须有结构化依据。
-- 让模型读一句 spec 自由发挥，等于放任幻觉——
-- 答辩被问「这个结论哪来的」就答不上。
--
-- 同时补齐 A/DBL/框高进入可维护范围（此前只在表里，后台表单改不了）。
--
-- 本脚本可重复执行。
-- =========================================================

USE ml_trade;

SET @has_col := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'product_spu' AND COLUMN_NAME = 'material'
);

SET @ddl := IF(@has_col = 0,
    'ALTER TABLE product_spu
        ADD COLUMN material    VARCHAR(32) NULL COMMENT ''材质：纯钛/TR90/板材/合金'' AFTER image,
        ADD COLUMN frame_shape VARCHAR(32) NULL COMMENT ''框型：全框/半框/无框，圆/方/飞行员'' AFTER material,
        ADD COLUMN face_fit    VARCHAR(64) NULL COMMENT ''适合脸型：圆脸/方脸/长脸/鹅蛋脸'' AFTER frame_shape,
        ADD COLUMN weight_g    INT NULL COMMENT ''整架重量(g)'' AFTER face_fit',
    'DO 0');

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 给演示镜架补上卖点，便于答辩演示与 Agent 讲解
UPDATE product_spu
SET material = '纯钛', frame_shape = '全框 方框', face_fit = '圆脸、鹅蛋脸', weight_g = 12
WHERE id = 1 AND material IS NULL;

UPDATE product_spu
SET material = 'TR90', frame_shape = '全框 圆框', face_fit = '方脸、长脸', weight_g = 9
WHERE id = 2 AND material IS NULL;
