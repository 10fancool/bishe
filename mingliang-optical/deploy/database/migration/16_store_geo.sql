-- =========================================================
-- 门店经纬度（高德地图打点用）
-- =========================================================

USE ml_store;

ALTER TABLE store
    ADD COLUMN longitude DECIMAL(10, 6) NULL COMMENT '经度' AFTER address,
    ADD COLUMN latitude DECIMAL(10, 6) NULL COMMENT '纬度' AFTER longitude;

-- 厦门三家店，坐标为高德 POI 检索所得（GCJ-02，与高德底图一致）
UPDATE store SET longitude = 118.082665, latitude = 24.452752, phone = '0592-2118123' WHERE id = 1;
UPDATE store SET longitude = 118.126101, latitude = 24.500849 WHERE id = 2;
UPDATE store SET longitude = 118.092658, latitude = 24.573357 WHERE id = 3;
