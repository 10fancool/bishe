-- =========================================================
-- A4 菜单补全：让后台菜单完全由 sys_menu 驱动
-- 可重复执行
-- =========================================================

USE ml_user;

-- 清掉与 13/15 重复的旧菜单（3 排班预约 = 13 排班号源；5 商品管理 = 15 商品管理）
DELETE FROM sys_role_menu WHERE menu_id IN (3, 5);
DELETE FROM sys_menu WHERE id IN (3, 5);

INSERT INTO sys_menu (id, parent_id, name, path, perm, icon, type, sort)
SELECT 16, 0, '验光师档案', '/store/optometrist', 'optometrist:list', 'user', 1, 3 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE id = 16);

INSERT INTO sys_menu (id, parent_id, name, path, perm, icon, type, sort)
SELECT 17, 0, '处方复核', '/qc/review', 'qc:review', 'eye', 1, 9 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE id = 17);

INSERT INTO sys_menu (id, parent_id, name, path, perm, icon, type, sort)
SELECT 18, 0, '会员管理', '/member/list', 'member:list', 'user', 1, 10 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE id = 18);

INSERT INTO sys_menu (id, parent_id, name, path, perm, icon, type, sort)
SELECT 19, 0, '调修工单', '/repair/list', 'repair:list', 'list', 1, 11 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE id = 19);

INSERT INTO sys_menu (id, parent_id, name, path, perm, icon, type, sort)
SELECT 20, 0, '日志审计', '/audit/list', 'audit:list', 'cog', 1, 13 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE id = 20);

-- 授权
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM sys_role r
JOIN sys_menu m ON m.id IN (16, 17, 18, 19, 20)
WHERE (
        (m.id IN (16, 17, 19, 20) AND r.code IN ('STORE_MGR', 'HQ_OPS', 'SYS_ADMIN'))
     OR (m.id = 18 AND r.code IN ('STORE_MGR', 'HQ_OPS', 'SYS_ADMIN', 'SALES'))
      )
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id = r.id AND x.menu_id = m.id);

-- 店员也能到店核销 → 需要预约管理
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.id, 14 FROM sys_role r
WHERE r.code = 'SALES'
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id = r.id AND x.menu_id = 14);
