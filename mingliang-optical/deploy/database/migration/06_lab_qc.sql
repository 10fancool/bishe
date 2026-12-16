-- =========================================================
-- 加工工序、取镜核销、处方质控
-- 该脚本在已初始化的库上执行一次即可
-- =========================================================

-- ---------- 交易库：加工单 + 工序节点 ----------
USE ml_trade;

CREATE TABLE IF NOT EXISTS lab_order (
    id           BIGINT PRIMARY KEY AUTO_INCREMENT,
    lab_no       VARCHAR(32) NOT NULL,
    order_no     VARCHAR(32) NOT NULL,
    store_id     BIGINT NOT NULL,
    member_id    BIGINT NOT NULL,
    sku_name     VARCHAR(255),
    lens_type    VARCHAR(16) DEFAULT 'STOCK' COMMENT 'STOCK 库存片 / CUSTOM 定制片',
    current_seq  INT DEFAULT 0 COMMENT '已完成到第几道工序',
    status       VARCHAR(16) DEFAULT 'PROCESSING' COMMENT 'PROCESSING / DONE',
    expect_time  DATETIME,
    create_time  DATETIME,
    UNIQUE KEY uk_lab_no (lab_no),
    KEY idx_order_no (order_no),
    KEY idx_store (store_id, status)
) ENGINE = InnoDB COMMENT '加工单';

CREATE TABLE IF NOT EXISTS lab_process_node (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    lab_no      VARCHAR(32) NOT NULL,
    node_code   VARCHAR(32) NOT NULL,
    node_name   VARCHAR(32) NOT NULL,
    seq         INT NOT NULL,
    status      VARCHAR(16) DEFAULT 'PENDING' COMMENT 'PENDING / DONE',
    operator    VARCHAR(64),
    remark      VARCHAR(255),
    finish_time DATETIME,
    KEY idx_lab_no (lab_no)
) ENGINE = InnoDB COMMENT '加工工序节点';

-- 订单增加取镜码与核销状态
ALTER TABLE order_main
    ADD COLUMN pickup_code   VARCHAR(16) NULL COMMENT '取镜码' AFTER expect_time,
    ADD COLUMN pickup_status VARCHAR(16) DEFAULT 'WAITING' COMMENT 'WAITING 待取 / PICKED 已取' AFTER pickup_code,
    ADD COLUMN pickup_time   DATETIME NULL COMMENT '核销时间' AFTER pickup_status;

-- ---------- 门店库：处方质控字段 ----------
USE ml_store;

ALTER TABLE optometry_record
    ADD COLUMN risk_level     VARCHAR(16) DEFAULT 'NORMAL' COMMENT 'NORMAL / HIGH' AFTER remark,
    ADD COLUMN risk_reason    VARCHAR(255) NULL COMMENT '命中的风险规则' AFTER risk_level,
    ADD COLUMN review_status  VARCHAR(16) DEFAULT 'NOT_REQUIRED' COMMENT 'NOT_REQUIRED / PENDING / APPROVED / REJECTED' AFTER risk_reason,
    ADD COLUMN review_remark  VARCHAR(255) NULL AFTER review_status,
    ADD COLUMN reviewer       VARCHAR(64) NULL AFTER review_remark,
    ADD COLUMN review_time    DATETIME NULL AFTER reviewer;
