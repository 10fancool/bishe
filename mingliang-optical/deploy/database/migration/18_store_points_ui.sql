-- =========================================================
-- 门店虚拟位置、积分抵扣/奖励、后台角色菜单收口
-- 在已有 01～17 基础上执行一次
-- =========================================================

USE ml_trade;

ALTER TABLE order_main
    ADD COLUMN points_used INT DEFAULT 0 COMMENT '下单使用积分' AFTER pickup_type,
    ADD COLUMN points_discount DECIMAL(10, 2) DEFAULT 0 COMMENT '积分抵扣金额' AFTER points_used,
    ADD COLUMN points_earned INT DEFAULT 0 COMMENT '支付后奖励积分' AFTER points_discount;

USE ml_user;

ALTER TABLE point_log
    ADD INDEX idx_biz_no (biz_no);

-- 日志审计仅保留给管理员/总部，店长和普通员工不再显示
DELETE rm
FROM sys_role_menu rm
JOIN sys_role r ON r.id = rm.role_id
JOIN sys_menu m ON m.id = rm.menu_id
WHERE r.code = 'STORE_MGR'
  AND m.path = '/audit/list';

USE ml_store;

-- 为演示门店补充稳定的虚拟经纬度（厦门），前端使用本地虚拟地图展示
UPDATE store SET longitude = 118.082665, latitude = 24.452752 WHERE id = 1;
UPDATE store SET longitude = 118.126101, latitude = 24.500849 WHERE id = 2;
UPDATE store SET longitude = 118.092658, latitude = 24.573357 WHERE id = 3;
