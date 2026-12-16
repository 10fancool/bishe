-- =========================================================
-- B1 新增后台菜单：排班号源 / 预约管理 / 商品管理
-- 可重复执行
-- =========================================================

USE ml_user;

INSERT INTO sys_menu (id, parent_id, name, path, perm, icon, type, sort)
SELECT 13, 0, '排班号源', '/store/schedule', 'schedule:list', 'Calendar', 1, 3 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE id = 13);

INSERT INTO sys_menu (id, parent_id, name, path, perm, icon, type, sort)
SELECT 14, 0, '预约管理', '/store/appointment', 'appointment:list', 'AlarmClock', 1, 3 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE id = 14);

INSERT INTO sys_menu (id, parent_id, name, path, perm, icon, type, sort)
SELECT 15, 0, '商品管理', '/trade/product', 'product:manage', 'Goods', 1, 5 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE id = 15);

-- 授权：店长 / 总部 / 管理员
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM sys_role r
JOIN sys_menu m ON m.id IN (13, 14, 15)
WHERE r.code IN ('STORE_MGR', 'HQ_OPS', 'SYS_ADMIN')
  AND NOT EXISTS (
    SELECT 1 FROM sys_role_menu x WHERE x.role_id = r.id AND x.menu_id = m.id
  );
