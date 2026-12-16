-- =========================================================
-- 验光师档案关联登录账号
-- 原方案仅靠「同门店 + 同名」隐式约定，改名/重名都会断链；
-- 这里补 user_id 外键语义，并回填演示数据中能唯一确定的关联。
-- =========================================================
USE ml_store;

ALTER TABLE optometrist
    ADD COLUMN user_id BIGINT NULL COMMENT '关联登录账号 sys_user.id' AFTER store_id;

-- 一个员工账号最多只能关联一条验光师档案；NULL 不受唯一索引限制
CREATE UNIQUE INDEX uk_optometrist_user ON optometrist (user_id);

-- 回填：同门店、同名、非顾客、启用且具备 OPTOMETRY 岗位的账号；
-- 同店同名有多个账号时取最早创建的一个，无法唯一确定的不做猜测。
UPDATE optometrist o
JOIN ml_user.sys_user u
  ON u.store_id = o.store_id
 AND u.real_name = o.name
 AND u.member_id IS NULL
 AND u.status = 1
SET o.user_id = u.id
WHERE o.user_id IS NULL
  AND EXISTS (
      SELECT 1
      FROM ml_user.sys_user_role ur
      JOIN ml_user.sys_role r ON r.id = ur.role_id
      WHERE ur.user_id = u.id
        AND r.code = 'OPTOMETRY'
        AND (ur.expire_at IS NULL OR ur.expire_at > NOW())
  )
  AND u.id = (
      SELECT MIN(u2.id)
      FROM ml_user.sys_user u2
      JOIN ml_user.sys_user_role ur2 ON ur2.user_id = u2.id
      JOIN ml_user.sys_role r2 ON r2.id = ur2.role_id
      WHERE u2.store_id = o.store_id
        AND u2.real_name = o.name
        AND u2.member_id IS NULL
        AND u2.status = 1
        AND r2.code = 'OPTOMETRY'
        AND (ur2.expire_at IS NULL OR ur2.expire_at > NOW())
  );
