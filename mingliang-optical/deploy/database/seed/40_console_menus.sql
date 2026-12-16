-- 40_console_menus.sql
-- 门店工作台导航统一由 sys_menu / sys_role_menu 驱动，
-- 修复“后台角色菜单授权对工作台导航不生效”的问题。
-- 可重复执行。

USE ml_user;

-- 一级目录：门店工作台
INSERT INTO sys_menu (parent_id, name, path, perm, icon, type, sort)
SELECT 0, '门店工作台', '/console', 'console:view', 'monitor', 0, 90
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/console');

SET @console_parent = (SELECT id FROM sys_menu WHERE path = '/console' ORDER BY id LIMIT 1);

-- 二级菜单：与 console/src/nav.js 的 NAV_ITEMS 一一对应
INSERT INTO sys_menu (parent_id, name, path, perm, icon, type, sort)
SELECT @console_parent, '今日待办', '/console/todo', 'console:todo:view', 'House', 1, 1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/console/todo');

INSERT INTO sys_menu (parent_id, name, path, perm, icon, type, sort)
SELECT @console_parent, '预约管理', '/console/appointments', 'console:appointment:view', 'Calendar', 1, 2
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/console/appointments');

INSERT INTO sys_menu (parent_id, name, path, perm, icon, type, sort)
SELECT @console_parent, '代客下单', '/console/delegated-order', 'console:delegated-order:view', 'EditPen', 1, 3
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/console/delegated-order');

INSERT INTO sys_menu (parent_id, name, path, perm, icon, type, sort)
SELECT @console_parent, '号源管理', '/console/schedule', 'console:schedule:view', 'Tickets', 1, 4
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/console/schedule');

INSERT INTO sys_menu (parent_id, name, path, perm, icon, type, sort)
SELECT @console_parent, '验光工作台', '/console/optometry', 'console:optometry:view', 'Aim', 1, 5
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/console/optometry');

INSERT INTO sys_menu (parent_id, name, path, perm, icon, type, sort)
SELECT @console_parent, '处方复核', '/console/review', 'console:review:view', 'Review', 1, 6
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/console/review');

INSERT INTO sys_menu (parent_id, name, path, perm, icon, type, sort)
SELECT @console_parent, '加工看板', '/console/lab', 'console:lab:view', 'Box', 1, 7
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/console/lab');

INSERT INTO sys_menu (parent_id, name, path, perm, icon, type, sort)
SELECT @console_parent, '订单 / 审核', '/console/orders', 'console:order:view', 'ShoppingCartFull', 1, 8
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/console/orders');

INSERT INTO sys_menu (parent_id, name, path, perm, icon, type, sort)
SELECT @console_parent, '镜架调修', '/console/repair', 'console:repair:view', 'Tools', 1, 9
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/console/repair');

INSERT INTO sys_menu (parent_id, name, path, perm, icon, type, sort)
SELECT @console_parent, '库存管理', '/console/inventory', 'console:inventory:view', 'Goods', 1, 10
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/console/inventory');

INSERT INTO sys_menu (parent_id, name, path, perm, icon, type, sort)
SELECT @console_parent, '员工授权', '/console/staff-grants', 'console:staff-grant:view', 'Key', 1, 11
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/console/staff-grants');

INSERT INTO sys_menu (parent_id, name, path, perm, icon, type, sort)
SELECT @console_parent, '敏感访问审批', '/console/access-approvals', 'console:access-approval:view', 'Lock', 1, 12
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/console/access-approvals');

-- 角色授权：口径与 console/src/nav.js 原角色白名单一致
INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.path = '/console'
WHERE r.code IN ('SALES', 'OPTOMETRY', 'LAB', 'QC', 'STORE_MGR', 'ORDER_AUDIT', 'HQ_OPS', 'SYS_ADMIN');

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.path = '/console/todo'
WHERE r.code IN ('SALES', 'OPTOMETRY', 'LAB', 'QC', 'STORE_MGR', 'ORDER_AUDIT', 'HQ_OPS', 'SYS_ADMIN');

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.path = '/console/appointments'
WHERE r.code IN ('SALES', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN');

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.path = '/console/delegated-order'
WHERE r.code IN ('SALES', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN');

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.path = '/console/schedule'
WHERE r.code IN ('STORE_MGR', 'HQ_OPS', 'SYS_ADMIN');

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.path = '/console/optometry'
WHERE r.code IN ('OPTOMETRY', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN');

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.path = '/console/review'
WHERE r.code IN ('STORE_MGR', 'HQ_OPS', 'SYS_ADMIN');

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.path = '/console/lab'
WHERE r.code IN ('LAB', 'QC', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN');

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.path = '/console/orders'
WHERE r.code IN ('SALES', 'LAB', 'QC', 'STORE_MGR', 'ORDER_AUDIT', 'HQ_OPS', 'SYS_ADMIN');

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.path = '/console/repair'
WHERE r.code IN ('SALES', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN');

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.path = '/console/inventory'
WHERE r.code IN ('SALES', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN');

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.path = '/console/staff-grants'
WHERE r.code IN ('STORE_MGR', 'HQ_OPS', 'SYS_ADMIN');

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.path = '/console/access-approvals'
WHERE r.code IN ('STORE_MGR');
