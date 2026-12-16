-- =========================================================
-- 多门店演示数据：2/3 号店的员工账号 + 基础数据
-- 可重复执行
-- =========================================================

USE ml_user;

-- 2 号店（SM广场）与 3 号店（集美万达）的店长 / 验光师 / 店员
INSERT INTO sys_user (username, password, real_name, phone, store_id, status, create_time)
SELECT 'manager02', '123456', '李强', '13900000012', 2, 1, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username = 'manager02');

INSERT INTO sys_user (username, password, real_name, phone, store_id, status, create_time)
SELECT 'manager03', '123456', '周敏', '13900000013', 3, 1, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username = 'manager03');

INSERT INTO sys_user (username, password, real_name, phone, store_id, status, create_time)
SELECT 'opto02', '123456', '赵敏', '13900000014', 2, 1, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username = 'opto02');

INSERT INTO sys_user (username, password, real_name, phone, store_id, status, create_time)
SELECT 'sales02', '123456', '陈静', '13900000015', 2, 1, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username = 'sales02');

-- 绑定角色：店长=3 验光师=4 加工=5 质检=6 店员=7
INSERT INTO sys_user_role (user_id, role_id)
SELECT u.id, 3 FROM sys_user u WHERE u.username IN ('manager02', 'manager03')
  AND NOT EXISTS (SELECT 1 FROM sys_user_role x WHERE x.user_id = u.id AND x.role_id = 3);

INSERT INTO sys_user_role (user_id, role_id)
SELECT u.id, 4 FROM sys_user u WHERE u.username = 'opto02'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role x WHERE x.user_id = u.id AND x.role_id = 4);

INSERT INTO sys_user_role (user_id, role_id)
SELECT u.id, 7 FROM sys_user u WHERE u.username = 'sales02'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role x WHERE x.user_id = u.id AND x.role_id = 7);

-- ---------- 门店库：补验光师 ----------
USE ml_store;

INSERT INTO optometrist (store_id, name, phone, gender, title, cert_no, years, tags, intro, hire_date, status, create_time)
SELECT 3, '孙倩', '13911110005', '女', '高级验光师', 'YS-2016-115678', 9, '青少年防控,视功能', '集美万达店骨干验光师，擅长青少年近视管理。', '2016-04-10', 1, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM optometrist WHERE store_id = 3 AND name = '孙倩');

INSERT INTO optometrist (store_id, name, phone, gender, title, cert_no, years, tags, intro, hire_date, status, create_time)
SELECT 3, '吴涛', '13911110006', '男', '国家二级', 'YS-2019-119012', 6, '高度近视,运动光学', '擅长运动场景配镜与高度近视镜片选型。', '2019-08-20', 1, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM optometrist WHERE store_id = 3 AND name = '吴涛');

-- 号源：2 号店（赵敏 id=4）、3 号店（孙倩、吴涛）未来 3 天
INSERT IGNORE INTO schedule_slot (store_id, optometrist_id, work_date, start_time, end_time, capacity, booked, status)
SELECT 2, 4, DATE_ADD(CURDATE(), INTERVAL d DAY), t.s, t.e, 1, 0, 1
FROM (SELECT 0 d UNION SELECT 1 UNION SELECT 2) dd
JOIN (SELECT '10:00:00' s, '10:30:00' e UNION SELECT '14:00:00', '14:30:00' UNION SELECT '15:00:00', '15:30:00') t;

INSERT IGNORE INTO schedule_slot (store_id, optometrist_id, work_date, start_time, end_time, capacity, booked, status)
SELECT 3, o.id, DATE_ADD(CURDATE(), INTERVAL d DAY), t.s, t.e, 1, 0, 1
FROM (SELECT 0 d UNION SELECT 1 UNION SELECT 2) dd
JOIN optometrist o ON o.store_id = 3 AND o.name IN ('孙倩', '吴涛')
JOIN (SELECT '10:00:00' s, '10:30:00' e UNION SELECT '14:30:00', '15:00:00') t;

-- ---------- 库存库：2/3 号店备货 ----------
USE ml_inventory;

INSERT IGNORE INTO inventory (sku_id, sku_name, store_id, qty, locked, version)
SELECT 1, '暴龙 BJ1234 纯钛全框', 2, 4, 0, 0 UNION ALL
SELECT 2, '陌森 MJ5678 TR90 54□17-142', 2, 6, 0, 0 UNION ALL
SELECT 3, '依视路 钻晶A4 1.60 -3.50/-1.25', 2, 8, 0, 0 UNION ALL
SELECT 5, '蔡司 1.67 单光 -4.00/-1.00', 2, 3, 0, 0 UNION ALL
SELECT 6, '明月 1.56 常规 -2.50/-0.50', 2, 12, 0, 0;

INSERT IGNORE INTO inventory (sku_id, sku_name, store_id, qty, locked, version)
SELECT 1, '暴龙 BJ1234 纯钛全框', 3, 3, 0, 0 UNION ALL
SELECT 2, '陌森 MJ5678 TR90 54□17-142', 3, 5, 0, 0 UNION ALL
SELECT 4, '依视路 钻晶A4 1.60 -3.25/-0.75', 3, 6, 0, 0 UNION ALL
SELECT 6, '明月 1.56 常规 -2.50/-0.50', 3, 10, 0, 0;
