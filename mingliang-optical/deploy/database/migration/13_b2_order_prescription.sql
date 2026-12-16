-- =========================================================
-- B2 订单绑定处方 + 镜片类型 + 取镜方式
-- 注意：本脚本只能执行一次（MySQL 不支持 ADD COLUMN IF NOT EXISTS）
-- =========================================================

USE ml_trade;

ALTER TABLE order_main
    ADD COLUMN prescription_id BIGINT NULL COMMENT '绑定的验光处方ID' AFTER member_id,
    ADD COLUMN lens_type VARCHAR(16) DEFAULT 'STOCK' COMMENT 'STOCK 库存片 / CUSTOM 定制片' AFTER total_amount,
    ADD COLUMN pickup_type VARCHAR(16) DEFAULT 'STORE' COMMENT 'STORE 到店自取 / EXPRESS 快递' AFTER lens_type;

CREATE INDEX idx_member_prescription ON order_main (member_id, prescription_id);
