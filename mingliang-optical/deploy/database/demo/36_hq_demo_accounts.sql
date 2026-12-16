-- 总部演示账号：与 frontend-v2 管理端登录页保持一致。
-- 可重复执行；首次登录后服务端会自动把明文演示密码升级为 BCrypt。
USE ml_user;

INSERT INTO sys_user (username, password, real_name, phone, store_id, status, create_time)
SELECT 'hq01', '123456', '总部运营', '13900000020', NULL, 1, NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username = 'hq01');

INSERT INTO sys_user (username, password, real_name, phone, store_id, status, create_time)
SELECT 'hqAdmin01', '123456', '总部双角色', '13900000021', NULL, 1, NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username = 'hqAdmin01');

INSERT INTO sys_user_role (user_id, role_id)
SELECT u.id, r.id
FROM sys_user u
JOIN sys_role r ON r.code = 'HQ_OPS'
WHERE u.username IN ('hq01', 'hqAdmin01')
  AND NOT EXISTS (SELECT 1 FROM sys_user_role ur WHERE ur.user_id = u.id AND ur.role_id = r.id);

INSERT INTO sys_user_role (user_id, role_id)
SELECT u.id, r.id
FROM sys_user u
JOIN sys_role r ON r.code = 'SYS_ADMIN'
WHERE u.username = 'hqAdmin01'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role ur WHERE ur.user_id = u.id AND ur.role_id = r.id);
