-- =========================================================
-- v1.2 第六批：优惠券模板、领取、下单核销、取消退券
-- =========================================================

USE ml_trade;

CREATE TABLE IF NOT EXISTS coupon_template (
    id                BIGINT PRIMARY KEY AUTO_INCREMENT,
    code              VARCHAR(32) NOT NULL,
    name              VARCHAR(100) NOT NULL,
    type              VARCHAR(16) NOT NULL COMMENT 'FIXED / PERCENT',
    threshold_amount  DECIMAL(10,2) NOT NULL DEFAULT 0,
    discount_value    DECIMAL(10,4) NOT NULL,
    max_discount      DECIMAL(10,2),
    valid_from        DATETIME NOT NULL,
    valid_to          DATETIME NOT NULL,
    total_count       INT NOT NULL,
    issued_count      INT NOT NULL DEFAULT 0,
    per_member_limit  INT NOT NULL DEFAULT 1,
    status            TINYINT NOT NULL DEFAULT 1,
    create_by         VARCHAR(64),
    create_time       DATETIME,
    UNIQUE KEY uk_coupon_code (code)
) ENGINE = InnoDB COMMENT '优惠券活动模板';

CREATE TABLE IF NOT EXISTS member_coupon (
    id           BIGINT PRIMARY KEY AUTO_INCREMENT,
    coupon_no    VARCHAR(32) NOT NULL,
    template_id  BIGINT NOT NULL,
    member_id    BIGINT NOT NULL,
    status       VARCHAR(16) NOT NULL DEFAULT 'UNUSED',
    receive_time DATETIME,
    expire_at    DATETIME NOT NULL,
    used_time    DATETIME,
    order_no     VARCHAR(32),
    UNIQUE KEY uk_member_coupon_no (coupon_no),
    KEY idx_member_status (member_id, status),
    KEY idx_member_order (member_id, order_no)
) ENGINE = InnoDB COMMENT '会员优惠券';

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE order_main ADD COLUMN member_coupon_id BIGINT NULL COMMENT ''使用的会员优惠券'' AFTER total_amount',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'order_main'
      AND COLUMN_NAME = 'member_coupon_id'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE order_main ADD COLUMN coupon_discount DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT ''优惠券抵扣'' AFTER member_coupon_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_trade' AND TABLE_NAME = 'order_main'
      AND COLUMN_NAME = 'coupon_discount'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

INSERT IGNORE INTO coupon_template
    (code, name, type, threshold_amount, discount_value, max_discount,
     valid_from, valid_to, total_count, issued_count, per_member_limit,
     status, create_by, create_time)
VALUES
    ('CP-NEW100-030', '新客满 100 减 30', 'FIXED', 100.00, 30.00, NULL,
     NOW(), DATE_ADD(NOW(), INTERVAL 180 DAY), 500, 0, 1, 1, 'system', NOW()),
    ('CP-FRAME10-500', '镜架九折（最高减 50）', 'PERCENT', 500.00, 0.10, 50.00,
     NOW(), DATE_ADD(NOW(), INTERVAL 180 DAY), 300, 0, 2, 1, 'system', NOW());

USE ml_user;

INSERT INTO sys_menu
    (id, parent_id, name, path, perm, icon, type, sort)
SELECT 21, 0, '营销优惠券', '/trade/coupon', 'coupon:manage', 'Tickets', 1, 12
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE id = 21);

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.id, 21
FROM sys_role r
WHERE r.code IN ('SYS_ADMIN', 'HQ_OPS')
  AND NOT EXISTS (
      SELECT 1 FROM sys_role_menu x WHERE x.role_id = r.id AND x.menu_id = 21
  );
