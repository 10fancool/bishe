-- =========================================================
-- 38_role_code_unify_and_demo_accounts.sql
-- P1 口径统一与演示账号补齐（可重复执行）
--
-- 1) 业务对象资源类型历史拼写 OPTIMETRY 统一为 OPTOMETRY，
--    与角色码 / RoleCode.RESOURCE_OPTOMETRY 对齐（代码同步改造）；
-- 2) 补齐 LAB / QC 独立演示账号（此前只能由 opto01 兼岗，无法演示
--    独立蓝领岗位视角），以及 3 号店的店员与验光师账号，
--    使验证脚本可以覆盖 9 角色 × 3 门店的权限矩阵。
-- =========================================================

-- ---------- 1. 资源类型拼写统一 ----------
USE ml_user;

UPDATE sys_resource_grant
SET resource_type = 'OPTOMETRY'
WHERE resource_type = 'OPTIMETRY';

UPDATE sensitive_access_request
SET target_type = 'OPTOMETRY'
WHERE target_type = 'OPTIMETRY';

USE ml_store;

UPDATE field_access_policy
SET business_object = 'OPTOMETRY'
WHERE business_object = 'OPTIMETRY';

UPDATE sensitive_access_log
SET resource_type = 'OPTOMETRY'
WHERE resource_type = 'OPTIMETRY';

-- ---------- 2. 独立演示账号 ----------
USE ml_user;

-- 加工技师 lab01（1 号店，独立蓝领岗位视角）
INSERT INTO sys_user (username, password, real_name, phone, store_id, status, create_time)
SELECT 'lab01', '123456', '刘工', '13900000011', 1, 1, NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username = 'lab01');

INSERT INTO sys_user_role (user_id, role_id, reason, granted_by, create_time)
SELECT u.id, r.id, '演示数据：独立加工技师岗位', 'system', NOW()
FROM sys_user u
JOIN sys_role r ON r.code = 'LAB'
WHERE u.username = 'lab01'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role x WHERE x.user_id = u.id AND x.role_id = r.id);

-- 质检员 qc01（1 号店）
INSERT INTO sys_user (username, password, real_name, phone, store_id, status, create_time)
SELECT 'qc01', '123456', '陈检', '13900000012', 1, 1, NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username = 'qc01');

INSERT INTO sys_user_role (user_id, role_id, reason, granted_by, create_time)
SELECT u.id, r.id, '演示数据：独立质检员岗位', 'system', NOW()
FROM sys_user u
JOIN sys_role r ON r.code = 'QC'
WHERE u.username = 'qc01'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role x WHERE x.user_id = u.id AND x.role_id = r.id);

-- 3 号店店员 sales03
INSERT INTO sys_user (username, password, real_name, phone, store_id, status, create_time)
SELECT 'sales03', '123456', '何芳', '13900000030', 3, 1, NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username = 'sales03');

INSERT INTO sys_user_role (user_id, role_id, reason, granted_by, create_time)
SELECT u.id, r.id, '演示数据：3 号店店员', 'system', NOW()
FROM sys_user u
JOIN sys_role r ON r.code = 'SALES'
WHERE u.username = 'sales03'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role x WHERE x.user_id = u.id AND x.role_id = r.id);

-- 3 号店验光师 opto03
INSERT INTO sys_user (username, password, real_name, phone, store_id, status, create_time)
SELECT 'opto03', '123456', '郑洁', '13900000031', 3, 1, NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username = 'opto03');

INSERT INTO sys_user_role (user_id, role_id, reason, granted_by, create_time)
SELECT u.id, r.id, '演示数据：3 号店验光师', 'system', NOW()
FROM sys_user u
JOIN sys_role r ON r.code = 'OPTOMETRY'
WHERE u.username = 'opto03'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role x WHERE x.user_id = u.id AND x.role_id = r.id);

-- ---------- 3. 3 号店验光师档案（排班对象，与登录账号按姓名约定关联） ----------
USE ml_store;

INSERT INTO optometrist (store_id, name, title, years, status, create_time)
SELECT 3, '郑洁', '高级验光师', 6, 1, NOW()
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM optometrist WHERE store_id = 3 AND name = '郑洁'
);
