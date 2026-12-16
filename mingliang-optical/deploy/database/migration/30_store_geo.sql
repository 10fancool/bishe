-- 30_store_geo.sql
-- 门店拜访城市与坐标校正（厦门三家店）
--
-- 背景：种子数据原先是上海商圈占位值（人民广场 / 徐家汇 / 五角场），坐标落在商圈中心
-- 而不是门店门牌地址，偏差 300~520 米。后果有两个：
--   1. 地图上三家店挤在路口，看不出真实方位；
--   2. 「推荐最近门店」按直线距离排序，几百米误差足以把顺序颠倒。
-- 现统一迁到厦门，坐标取高德开放平台 POI 检索结果（GCJ-02，与高德底图一致）：
--   中华城店   思明区思明南路 195 号  → 中华城（思明南路 195 号）
--   SM广场店   湖里区嘉禾路 468 号    → SM城市广场（厦门湖里店）
--   集美万达店 集美区银江路 137 号    → 万达广场（厦门集美店）
--
-- 幂等：按主键 id 更新，重复执行结果一致。
-- 旧库迁移：直接重跑本脚本即可（不依赖旧店名匹配）。

UPDATE ml_store.store
   SET name = '明亮视光 · 中华城店', city = '厦门',
       address = '思明区思明南路 195 号 中华城 3F', phone = '0592-2118123',
       longitude = 118.082665, latitude = 24.452752
 WHERE id = 1;

UPDATE ml_store.store
   SET name = '明亮视光 · SM广场店', city = '厦门',
       address = '湖里区嘉禾路 468 号 SM城市广场 2F', phone = '0592-5588123',
       longitude = 118.126101, latitude = 24.500849
 WHERE id = 2;

UPDATE ml_store.store
   SET name = '明亮视光 · 集美万达店', city = '厦门',
       address = '集美区银江路 137 号 万达广场 1F', phone = '0592-6088123',
       longitude = 118.092658, latitude = 24.573357
 WHERE id = 3;

-- 校验：三家店应互不重叠，且都落在厦门市内
SELECT id, name, city, address, longitude, latitude
  FROM ml_store.store
 WHERE name LIKE '明亮视光%'
 ORDER BY id;
