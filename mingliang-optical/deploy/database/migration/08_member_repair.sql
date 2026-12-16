-- =========================================================
-- 会员积分、业务审计、镜架调修、站内通知
-- =========================================================

-- ---------- 会员库 ----------
USE ml_user;

CREATE TABLE IF NOT EXISTS point_log (
    id            BIGINT PRIMARY KEY AUTO_INCREMENT,
    member_id     BIGINT NOT NULL,
    change_points INT NOT NULL COMMENT '正数增加，负数扣减',
    balance       INT COMMENT '变动后余额',
    reason        VARCHAR(128),
    biz_no        VARCHAR(64),
    operator_user_id BIGINT,
    operator_name VARCHAR(64),
    create_time   DATETIME,
    KEY idx_member (member_id)
) ENGINE = InnoDB COMMENT '积分流水';

CREATE TABLE IF NOT EXISTS audit_log (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id     BIGINT,
    username    VARCHAR(64),
    action      VARCHAR(64) COMMENT 'LOGIN / ORDER_ADVANCE / PICKUP / RX_REVIEW …',
    detail      VARCHAR(500),
    ip          VARCHAR(64),
    trace_id    VARCHAR(64),
    store_id    BIGINT,
    role_code   VARCHAR(64),
    result      VARCHAR(16) COMMENT 'SUCCESS / DENY / FAIL',
    create_time DATETIME,
    KEY idx_action (action),
    KEY idx_time (create_time)
) ENGINE = InnoDB COMMENT '业务操作审计';

INSERT INTO point_log (member_id, change_points, balance, reason, biz_no, create_time) VALUES
(1, 1280, 1280, '历史消费累计', NULL, NOW()),
(2, 640,  640,  '历史消费累计', NULL, NOW()),
(3, 120,  120,  '开卡礼',       NULL, NOW());

-- ---------- 交易库 ----------
USE ml_trade;

CREATE TABLE IF NOT EXISTS repair_order (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    repair_no   VARCHAR(32) NOT NULL,
    order_no    VARCHAR(32) COMMENT '关联配镜订单，可为空',
    member_id   BIGINT NOT NULL,
    store_id    BIGINT NOT NULL,
    type        VARCHAR(32) COMMENT '镜架变形 / 螺丝松动 / 鼻托更换 / 镜片崩边 / 其他',
    description VARCHAR(500),
    status      VARCHAR(16) DEFAULT 'PENDING' COMMENT 'PENDING 待受理 / PROCESSING 处理中 / DONE 已完成 / REJECTED 已拒绝',
    handler     VARCHAR(64),
    reply       VARCHAR(255),
    finish_time DATETIME,
    create_time DATETIME,
    UNIQUE KEY uk_repair_no (repair_no),
    KEY idx_member (member_id),
    KEY idx_store (store_id, status)
) ENGINE = InnoDB COMMENT '镜架调修工单';

CREATE TABLE IF NOT EXISTS notify_message (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    member_id   BIGINT NULL COMMENT '顾客消息的会员ID；员工消息为空',
    user_id     BIGINT NULL COMMENT '指定员工消息的账号ID；按角色发送时为空',
    role_code   VARCHAR(64) NULL COMMENT '员工消息目标角色',
    store_id    BIGINT NULL COMMENT '员工消息目标门店',
    title       VARCHAR(128) NOT NULL,
    content     VARCHAR(500),
    type        VARCHAR(32) COMMENT 'ORDER / PICKUP / POINT / SYSTEM / ORDER_AUDIT / RX_REVIEW',
    biz_no      VARCHAR(64),
    read_flag   TINYINT DEFAULT 0,
    dedupe_key  VARCHAR(255) NULL COMMENT '事件幂等键',
    create_time DATETIME,
    KEY idx_member (member_id, read_flag),
    KEY idx_staff (member_id, store_id, role_code, read_flag)
) ENGINE = InnoDB COMMENT '站内通知';
