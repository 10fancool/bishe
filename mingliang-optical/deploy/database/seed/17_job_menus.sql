-- =========================================================
-- 工种菜单补齐：让「按工种进入」后每个人都能看到自己的页面
-- 可重复执行
-- =========================================================

USE ml_user;

-- 质检员需要处方复核
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM sys_role r, sys_menu m
WHERE r.code = 'QC' AND m.path = '/qc/review'
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id = r.id AND x.menu_id = m.id);

-- 验光师需要查会员档案（建档时要核对客户）
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM sys_role r, sys_menu m
WHERE r.code = 'OPTOMETRY' AND m.path = '/member/list'
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id = r.id AND x.menu_id = m.id);

-- 店员需要调修工单（前台受理）
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM sys_role r, sys_menu m
WHERE r.code = 'SALES' AND m.path = '/repair/list'
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id = r.id AND x.menu_id = m.id);
