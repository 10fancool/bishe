-- =========================================================
-- 43_demo_business_data.sql
-- 真实化演示数据：商品/三店库存/会员/门店员工/验光师号源
-- 可重复执行；不重置已有库存，不覆盖已有账号密码。
-- =========================================================

-- ---------- 1. 清理无订单引用的按钮测试商品 ----------
USE ml_trade;

CREATE TEMPORARY TABLE tmp_demo_test_sku (sku_id BIGINT PRIMARY KEY);
INSERT INTO tmp_demo_test_sku
SELECT k.id
FROM product_sku k
LEFT JOIN product_spu s ON s.id = k.spu_id
LEFT JOIN order_item oi ON oi.sku_id = k.id
WHERE oi.id IS NULL
  AND (k.sku_code LIKE 'BTN-%' OR k.sku_code LIKE 'TEST-%' OR k.sku_code LIKE 'DEMO-%'
       OR s.name LIKE '按钮验收%' OR s.name LIKE '测试镜架%' OR s.name LIKE '演示镜架%');

DELETE FROM ml_inventory.stock_log WHERE sku_id IN (SELECT sku_id FROM tmp_demo_test_sku);
DELETE FROM ml_inventory.inventory WHERE sku_id IN (SELECT sku_id FROM tmp_demo_test_sku);
DELETE k FROM product_sku k JOIN tmp_demo_test_sku t ON t.sku_id = k.id;

DELETE s FROM product_spu s
WHERE (s.name LIKE '按钮验收%' OR s.name LIKE '测试镜架%' OR s.name LIKE '演示镜架%')
  AND NOT EXISTS (SELECT 1 FROM product_sku k WHERE k.spu_id = s.id);
DROP TEMPORARY TABLE tmp_demo_test_sku;

-- ---------- 2. 顾客测试账号与真实化会员 ----------
USE ml_user;

UPDATE sys_user SET real_name = '测试账号' WHERE username = 'customer01';
UPDATE member SET name = '测试账号' WHERE phone = '13800138001';

INSERT INTO member (phone, name, level, points, store_id, create_time)
SELECT d.phone, d.name, d.level, d.points, d.store_id, NOW()
FROM (
    SELECT '13800138011' phone, '林晓雯' name, '金卡' level, 2680 points, 1 store_id
    UNION ALL SELECT '13800138012', '陈宇凡', '银卡', 1260, 2
    UNION ALL SELECT '13800138013', '苏婉清', '普通', 360, 3
    UNION ALL SELECT '13800138014', '周子昂', '银卡', 980, 1
    UNION ALL SELECT '13800138015', '赵嘉怡', '普通', 180, 2
) d
WHERE NOT EXISTS (SELECT 1 FROM member m WHERE m.phone = d.phone);

INSERT INTO sys_user (username, password, real_name, phone, store_id, member_id, status, create_time)
SELECT d.username, '123456', m.name, m.phone, m.store_id, m.id, 1, NOW()
FROM (
    SELECT 'linxiaowen' username, '13800138011' phone
    UNION ALL SELECT 'chenyufan', '13800138012'
    UNION ALL SELECT 'suwanqing', '13800138013'
    UNION ALL SELECT 'zhouziang', '13800138014'
    UNION ALL SELECT 'zhaojiayi', '13800138015'
) d
JOIN member m ON m.phone = d.phone
WHERE NOT EXISTS (SELECT 1 FROM sys_user u WHERE u.username = d.username);

-- ---------- 3. 门店员工账号 ----------
INSERT INTO sys_user (username, password, real_name, phone, store_id, member_id, status, create_time)
SELECT d.username, '123456', d.real_name, d.phone, d.store_id, NULL, 1, NOW()
FROM (
    SELECT 'xuzhiyuan' username, '徐志远' real_name, '13910001001' phone, 1 store_id
    UNION ALL SELECT 'linxiao', '林晓', '13910001002', 1
    UNION ALL SELECT 'yangzhixing', '杨志兴', '13910001003', 2
    UNION ALL SELECT 'huangjing', '黄静', '13910001004', 2
    UNION ALL SELECT 'gaocheng', '高晟', '13910001005', 2
    UNION ALL SELECT 'luojiayi', '罗嘉怡', '13910001006', 2
    UNION ALL SELECT 'zhenghao', '郑浩', '13910001007', 3
    UNION ALL SELECT 'weilan', '韦岚', '13910001008', 3
    UNION ALL SELECT 'pengbo', '彭博', '13910001009', 3
    UNION ALL SELECT 'tangxin', '唐欣', '13910001010', 3
) d
WHERE NOT EXISTS (SELECT 1 FROM sys_user u WHERE u.username = d.username);

-- 员工、会员统一按角色代码绑定，避免依赖固定角色 ID。
INSERT INTO sys_user_role (user_id, role_id, reason, granted_by, create_time)
SELECT u.id, r.id, '真实化演示数据', 'system', NOW()
FROM (
    SELECT 'linxiaowen' username, 'CONSUMER' role_code
    UNION ALL SELECT 'chenyufan', 'CONSUMER'
    UNION ALL SELECT 'suwanqing', 'CONSUMER'
    UNION ALL SELECT 'zhouziang', 'CONSUMER'
    UNION ALL SELECT 'zhaojiayi', 'CONSUMER'
    UNION ALL SELECT 'xuzhiyuan', 'OPTOMETRY'
    UNION ALL SELECT 'linxiao', 'SALES'
    UNION ALL SELECT 'yangzhixing', 'STORE_MGR'
    UNION ALL SELECT 'yangzhixing', 'ORDER_AUDIT'
    UNION ALL SELECT 'huangjing', 'OPTOMETRY'
    UNION ALL SELECT 'huangjing', 'QC'
    UNION ALL SELECT 'gaocheng', 'LAB'
    UNION ALL SELECT 'gaocheng', 'QC'
    UNION ALL SELECT 'luojiayi', 'SALES'
    UNION ALL SELECT 'zhenghao', 'STORE_MGR'
    UNION ALL SELECT 'zhenghao', 'ORDER_AUDIT'
    UNION ALL SELECT 'weilan', 'OPTOMETRY'
    UNION ALL SELECT 'weilan', 'QC'
    UNION ALL SELECT 'pengbo', 'LAB'
    UNION ALL SELECT 'pengbo', 'QC'
    UNION ALL SELECT 'tangxin', 'SALES'
) d
JOIN sys_user u ON u.username = d.username
JOIN sys_role r ON r.code = d.role_code
WHERE NOT EXISTS (
    SELECT 1 FROM sys_user_role ur WHERE ur.user_id = u.id AND ur.role_id = r.id
);

-- ---------- 4. 验光师档案与未来 7 天号源 ----------
USE ml_store;

INSERT INTO optometrist
    (store_id, user_id, name, phone, gender, title, cert_no, years, tags, intro, hire_date, status, create_time)
SELECT d.store_id, u.id, d.name, u.phone, d.gender, d.title, d.cert_no, d.years, d.tags, d.intro, d.hire_date, 1, NOW()
FROM (
    SELECT 1 store_id, 'xuzhiyuan' username, '徐志远' name, '男' gender,
           '国家二级验光师' title, 'XM-OPT-2018-001' cert_no, 8 years,
           '成人验光,视功能,高度近视' tags,
           '擅长成人综合验光、双眼视功能检查及高度近视配镜方案。' intro, '2018-03-12' hire_date
    UNION ALL SELECT 2, 'huangjing', '黄静', '女', '高级验光师', 'XM-OPT-2019-014', 7,
           '青少年防控,角膜接触镜,视功能',
           '专注青少年近视管理、视功能训练与角膜接触镜适配评估。', '2019-06-18'
    UNION ALL SELECT 3, 'weilan', '韦岚', '女', '高级验光师', 'XM-OPT-2020-021', 6,
           '青少年防控,渐进多焦点,视疲劳',
           '擅长青少年近视防控、办公人群视疲劳分析与渐进镜片验配。', '2020-04-08'
) d
JOIN ml_user.sys_user u ON u.username = d.username
WHERE NOT EXISTS (
    SELECT 1 FROM optometrist o WHERE o.user_id = u.id OR (o.store_id = d.store_id AND o.name = d.name)
);

INSERT INTO schedule_slot (store_id, optometrist_id, work_date, start_time, end_time, capacity, booked, status)
SELECT o.store_id, o.id, DATE_ADD(CURDATE(), INTERVAL days.day_num DAY),
       times.start_time, times.end_time, 2, 0, 1
FROM optometrist o
JOIN ml_user.sys_user u ON u.id = o.user_id
JOIN (
    SELECT 0 day_num UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3
    UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6
) days
JOIN (
    SELECT '10:00:00' start_time, '10:30:00' end_time
    UNION ALL SELECT '14:00:00', '14:30:00'
    UNION ALL SELECT '16:00:00', '16:30:00'
) times
WHERE u.username IN ('xuzhiyuan', 'huangjing', 'weilan')
  AND NOT EXISTS (
      SELECT 1 FROM schedule_slot ss
      WHERE ss.optometrist_id = o.id
        AND ss.work_date = DATE_ADD(CURDATE(), INTERVAL days.day_num DAY)
        AND ss.start_time = times.start_time
  );

-- ---------- 5. 真实化商品 SPU ----------
USE ml_trade;

INSERT INTO product_spu
    (name, brand, category, image, material, frame_shape, face_fit, weight_g,
     frame_width_a, frame_bridge_dbl, frame_height_b, status, create_time)
SELECT d.name, d.brand, d.category, d.image, d.material, d.frame_shape, d.face_fit, d.weight_g,
       d.frame_width_a, d.frame_bridge_dbl, d.frame_height_b, 1, NOW()
FROM (
    SELECT '雷朋 RX5283 复古圆框' name, '雷朋' brand, 'FRAME' category,
           '/api/trade/images/frame-rayban-rx5283.jpg' image, '板材' material, '圆框' frame_shape,
           '通用/椭圆脸' face_fit, 24 weight_g, 51 frame_width_a, 21 frame_bridge_dbl, 45 frame_height_b
    UNION ALL SELECT '夏蒙 ZT19860 Z钛商务半框', '夏蒙', 'FRAME',
           '/api/trade/images/frame-charmant-zt19860.jpg', '纯钛', '半框', '商务/方脸', 16, 54, 17, 35
    UNION ALL SELECT '暴龙 BJ6088 轻钛方框', '暴龙', 'FRAME',
           '/api/trade/images/frame-titanium.jpg', '纯钛', '方框', '圆脸/椭圆脸', 18, 53, 18, 40
    UNION ALL SELECT '陌森 MJ6139 复古圆框', '陌森', 'FRAME',
           '/api/trade/images/frame-tr90.jpg', 'TR90', '圆框', '小脸/椭圆脸', 21, 50, 20, 47
    UNION ALL SELECT '帕森 TR90 复古半框', '帕森', 'FRAME',
           '/api/trade/images/frame-parzin-tr90.jpg', 'TR90', '半框', '商务/通用', 22, 52, 18, 42
    UNION ALL SELECT '海伦凯勒 H87017 板材黑框', '海伦凯勒', 'FRAME',
           '/api/trade/images/frame-helen-h87017.jpg', '板材', '方框', '圆脸/椭圆脸', 27, 52, 18, 44
    UNION ALL SELECT '依视路 钻晶膜岩 1.60 非球面', '依视路', 'LENS',
           '/api/trade/images/lens-essilor.jpg', NULL, NULL, NULL, NULL, NULL, NULL, NULL
    UNION ALL SELECT '蔡司 泽锐 1.67 防蓝光', '蔡司', 'LENS',
           '/api/trade/images/lens-zeiss.jpg', NULL, NULL, NULL, NULL, NULL, NULL, NULL
    UNION ALL SELECT '明月 PMC 超亮 1.60 非球面', '明月', 'LENS',
           '/api/trade/images/lens-mingyue.jpg', NULL, NULL, NULL, NULL, NULL, NULL, NULL
    UNION ALL SELECT '凯米 U2 1.60 非球面', '凯米', 'LENS',
           '/api/trade/images/lens-chemi-u2.jpg', NULL, NULL, NULL, NULL, NULL, NULL, NULL
) d
WHERE NOT EXISTS (SELECT 1 FROM product_spu s WHERE s.name = d.name);

-- ---------- 6. 商品 SKU ----------
INSERT INTO product_sku (spu_id, sku_code, spec, refractive_index, price, status)
SELECT s.id, d.sku_code, d.spec, d.refractive_index, d.price, 1
FROM (
    SELECT '雷朋 RX5283 复古圆框' spu_name, 'FRAME-RAYBAN-RX5283' sku_code, '51□21-145' spec, NULL refractive_index, 1280.00 price
    UNION ALL SELECT '夏蒙 ZT19860 Z钛商务半框', 'FRAME-CHARMANT-ZT19860', '54□17-145', NULL, 2380.00
    UNION ALL SELECT '暴龙 BJ6088 轻钛方框', 'FRAME-BOLON-BJ6088', '53□18-145', NULL, 1090.00
    UNION ALL SELECT '陌森 MJ6139 复古圆框', 'FRAME-MOLSION-MJ6139', '50□20-145', NULL, 560.00
    UNION ALL SELECT '帕森 TR90 复古半框', 'FRAME-PARZIN-TR90-BH', '52□18-145', NULL, 399.00
    UNION ALL SELECT '海伦凯勒 H87017 板材黑框', 'FRAME-HELEN-H87017', '52□18-145', NULL, 699.00
    UNION ALL SELECT '依视路 钻晶膜岩 1.60 非球面', 'LENS-ESSILOR-ROCK-160-150', '-1.50/-0.50', '1.60', 880.00
    UNION ALL SELECT '依视路 钻晶膜岩 1.60 非球面', 'LENS-ESSILOR-ROCK-160-450', '-4.50/-1.00', '1.60', 880.00
    UNION ALL SELECT '蔡司 泽锐 1.67 防蓝光', 'LENS-ZEISS-CLEAR-167-200', '-2.00/-0.75', '1.67', 1580.00
    UNION ALL SELECT '蔡司 泽锐 1.67 防蓝光', 'LENS-ZEISS-CLEAR-167-500', '-5.00/-1.25', '1.67', 1580.00
    UNION ALL SELECT '明月 PMC 超亮 1.60 非球面', 'LENS-MINGYUE-PMC-160-100', '-1.00/-0.50', '1.60', 460.00
    UNION ALL SELECT '明月 PMC 超亮 1.60 非球面', 'LENS-MINGYUE-PMC-160-350', '-3.50/-0.75', '1.60', 460.00
    UNION ALL SELECT '凯米 U2 1.60 非球面', 'LENS-CHEMI-U2-160-275', '-2.75/-0.50', '1.60', 390.00
    UNION ALL SELECT '凯米 U2 1.60 非球面', 'LENS-CHEMI-U2-160-475', '-4.75/-1.00', '1.60', 390.00
) d
JOIN product_spu s ON s.name = d.spu_name
WHERE NOT EXISTS (SELECT 1 FROM product_sku k WHERE k.sku_code = d.sku_code);

-- ---------- 7. 三家门店独立库存与预警阈值 ----------
USE ml_inventory;

INSERT IGNORE INTO inventory (sku_id, sku_name, store_id, qty, locked, warn_threshold, version)
SELECT k.id, CONCAT(s.name, ' ', k.spec), stores.store_id,
       CASE
           WHEN s.category = 'FRAME' AND stores.store_id = 1 THEN 5 + MOD(k.id, 6)
           WHEN s.category = 'FRAME' AND stores.store_id = 2 THEN 3 + MOD(k.id, 5)
           WHEN s.category = 'FRAME' THEN 2 + MOD(k.id, 4)
           WHEN stores.store_id = 1 THEN 10 + MOD(k.id, 8)
           WHEN stores.store_id = 2 THEN 7 + MOD(k.id, 7)
           ELSE 5 + MOD(k.id, 6)
       END AS qty,
       0,
       CASE WHEN s.category = 'FRAME' THEN 3 ELSE 5 END,
       0
FROM ml_trade.product_sku k
JOIN ml_trade.product_spu s ON s.id = k.spu_id
JOIN (SELECT 1 store_id UNION ALL SELECT 2 UNION ALL SELECT 3) stores
WHERE k.sku_code IN (
    'FRAME-RAYBAN-RX5283', 'FRAME-CHARMANT-ZT19860', 'FRAME-BOLON-BJ6088',
    'FRAME-MOLSION-MJ6139', 'FRAME-PARZIN-TR90-BH', 'FRAME-HELEN-H87017',
    'LENS-ESSILOR-ROCK-160-150', 'LENS-ESSILOR-ROCK-160-450',
    'LENS-ZEISS-CLEAR-167-200', 'LENS-ZEISS-CLEAR-167-500',
    'LENS-MINGYUE-PMC-160-100', 'LENS-MINGYUE-PMC-160-350',
    'LENS-CHEMI-U2-160-275', 'LENS-CHEMI-U2-160-475'
);

UPDATE inventory i
JOIN ml_trade.product_sku k ON k.id = i.sku_id
JOIN ml_trade.product_spu s ON s.id = k.spu_id
SET i.sku_name = CONCAT(s.name, ' ', k.spec)
WHERE k.sku_code IN (
    'FRAME-RAYBAN-RX5283', 'FRAME-CHARMANT-ZT19860', 'FRAME-BOLON-BJ6088',
    'FRAME-MOLSION-MJ6139', 'FRAME-PARZIN-TR90-BH', 'FRAME-HELEN-H87017',
    'LENS-ESSILOR-ROCK-160-150', 'LENS-ESSILOR-ROCK-160-450',
    'LENS-ZEISS-CLEAR-167-200', 'LENS-ZEISS-CLEAR-167-500',
    'LENS-MINGYUE-PMC-160-100', 'LENS-MINGYUE-PMC-160-350',
    'LENS-CHEMI-U2-160-275', 'LENS-CHEMI-U2-160-475'
);
