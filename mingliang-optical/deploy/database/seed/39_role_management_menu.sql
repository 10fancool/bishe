-- =========================================================
-- 39_role_management_menu.sql
-- P2 RBAC 闭环：字段策略菜单独立成行（可重复执行）
--
-- 背景：字段策略页此前借用「角色管理」菜单的 system:role:list 权限码匹配路由，
--       现在角色管理页正式落地（/user/roles），两者必须各有一个 sys_menu 入口，
--       否则「菜单由数据库驱动」的导航会互相挤压。
-- =========================================================

USE ml_user;

-- 字段策略菜单（平台视角专属，仅授 SYS_ADMIN）
INSERT INTO sys_menu (id, parent_id, name, path, perm, icon, type, sort)
SELECT 22, 0, '字段策略', '/store/optometry/policies', 'optometry:policy', 'Lock', 1, 12
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE id = 22);

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.id, 22
FROM sys_role r
WHERE r.code = 'SYS_ADMIN'
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id = r.id AND x.menu_id = 22);
