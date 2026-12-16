-- =========================================================
-- 双端账号体系：消费者账号绑定会员档案
-- =========================================================

USE ml_user;

-- 员工账号可以没有会员档案；消费者账号必须绑定 member.id
ALTER TABLE sys_user
    ADD COLUMN member_id BIGINT NULL COMMENT '消费者账号绑定的会员ID' AFTER store_id;

-- 消费者演示账号：张明 / 李婉，密码同为 123456
INSERT INTO sys_user (username, password, real_name, phone, store_id, member_id, status, create_time)
VALUES ('customer01', '123456', '张明', '13800138001', 1, 1, 1, NOW()),
       ('customer02', '123456', '李婉', '13800138002', 1, 2, 1, NOW());

-- 绑定 CONSUMER 角色（role_id = 8）
INSERT INTO sys_user_role (user_id, role_id)
SELECT id, 8 FROM sys_user WHERE username IN ('customer01', 'customer02');
