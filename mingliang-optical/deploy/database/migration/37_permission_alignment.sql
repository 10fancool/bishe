-- =========================================================
-- 37_permission_alignment.sql
-- P0 权限口径对齐（可重复执行）
--
-- 背景：权限审计发现三处「定义与实现脱节」，本脚本与代码改动配套：
--   1) QC 被授「处方复核」菜单但接口不放行 —— 复核是临床质控动作，
--      由店长（或获单据授权的员工）执行；QC 的质检职责在加工质检节点。
--      此处撤销 QC 的复核菜单授权，并修正角色备注（B6 口径 A）；
--   2) ORDER_AUDIT 无菜单、无字段披露策略行、无门店范围 —— 补菜单
--      （工作台/订单管理）与策略行（MASKED），门店范围由代码
--      CurrentUserGuard.STORE_SCOPED 纳入 ORDER_AUDIT 收口；
--   3) 字段策略配置接口收窄为 SYS_ADMIN（代码同步，无数据变更）。
-- =========================================================

USE ml_user;

-- 1. QC 不再拥有处方复核菜单（复核权限 = STORE_MGR + 单据级授权）
DELETE rm
FROM sys_role_menu rm
JOIN sys_role r ON r.id = rm.role_id
JOIN sys_menu m ON m.id = rm.menu_id
WHERE r.code = 'QC' AND m.path = '/qc/review';

-- 2. QC 角色备注与实现对齐：质检职责在加工质检节点，不做处方复核
UPDATE sys_role
SET remark = '加工质检（工序质检节点）；处方复核由店长执行'
WHERE code = 'QC' AND remark = '质检与复核';

-- 3. ORDER_AUDIT 补菜单：工作台 + 订单管理
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM sys_role r
JOIN sys_menu m ON m.path IN ('/dashboard', '/trade/order')
WHERE r.code = 'ORDER_AUDIT'
  AND NOT EXISTS (
      SELECT 1 FROM sys_role_menu x WHERE x.role_id = r.id AND x.menu_id = m.id
  );

-- ---------- 门店库：字段披露策略 ----------
USE ml_store;

-- 4. ORDER_AUDIT 策略行：审核岗查看验光单时返回脱敏摘要（最小披露）
INSERT IGNORE INTO field_access_policy
    (business_object, role_code, access_level, version, updated_by, update_time)
VALUES ('OPTIMETRY', 'ORDER_AUDIT', 'MASKED', 1, 'system', NOW());
