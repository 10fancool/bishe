-- =========================================================
-- 交易库：商品、订单、订单事件
-- =========================================================
CREATE DATABASE IF NOT EXISTS ml_trade DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE ml_trade;

CREATE TABLE IF NOT EXISTS product_spu (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    name        VARCHAR(128) NOT NULL,
    brand       VARCHAR(64),
    category    VARCHAR(32) NOT NULL COMMENT 'FRAME 镜架 / LENS 镜片',
    image       VARCHAR(255),
    status      TINYINT DEFAULT 1,
    create_time DATETIME
) ENGINE = InnoDB COMMENT '商品 SPU';

CREATE TABLE IF NOT EXISTS product_sku (
    id               BIGINT PRIMARY KEY AUTO_INCREMENT,
    spu_id           BIGINT NOT NULL,
    sku_code         VARCHAR(64) NOT NULL,
    spec             VARCHAR(64) COMMENT '光度或镜架尺寸',
    refractive_index VARCHAR(32) COMMENT '折射率，镜片专用',
    price            DECIMAL(10,2) NOT NULL,
    status           TINYINT DEFAULT 1,
    KEY idx_spu (spu_id)
) ENGINE = InnoDB COMMENT '商品 SKU';

CREATE TABLE IF NOT EXISTS order_main (
    id           BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_no     VARCHAR(32) NOT NULL,
    member_id    BIGINT NOT NULL,
    store_id     BIGINT NOT NULL,
    total_amount DECIMAL(10,2) NOT NULL,
    status       VARCHAR(32) NOT NULL COMMENT 'PENDING_AUDIT/PENDING_PAY/PENDING_LAB/LAB/PENDING_QC/PENDING_PICKUP/FINISHED/CANCELLED',
    pay_time     DATETIME,
    expect_time  DATETIME,
    remark       VARCHAR(255),
    create_time  DATETIME,
    UNIQUE KEY uk_order_no (order_no),
    KEY idx_member (member_id),
    KEY idx_store_status (store_id, status)
) ENGINE = InnoDB COMMENT '订单主表';

CREATE TABLE IF NOT EXISTS order_item (
    id       BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_no VARCHAR(32) NOT NULL,
    sku_id   BIGINT NOT NULL,
    sku_name VARCHAR(128),
    spec     VARCHAR(64),
    price    DECIMAL(10,2),
    qty      INT,
    KEY idx_order_no (order_no)
) ENGINE = InnoDB COMMENT '订单明细';

CREATE TABLE IF NOT EXISTS order_event (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_no    VARCHAR(32) NOT NULL,
    from_status VARCHAR(32),
    to_status   VARCHAR(32),
    operator    VARCHAR(64),
    remark      VARCHAR(255),
    create_time DATETIME,
    KEY idx_order_no (order_no)
) ENGINE = InnoDB COMMENT '订单状态流转事件，前台进度时间轴数据源';

-- ---------- 初始化数据 ----------

INSERT INTO product_spu (id, name, brand, category, image, status, create_time) VALUES
(1, '暴龙 BJ1234 纯钛全框',        '暴龙',   'FRAME', '/api/trade/images/frame-titanium.jpg', 1, NOW()),
(2, '陌森 MJ5678 TR90 轻框',       '陌森',   'FRAME', '/api/trade/images/frame-tr90.jpg', 1, NOW()),
(3, '依视路 钻晶A4 1.60 防蓝光',    '依视路', 'LENS',  '/api/trade/images/lens-essilor.jpg', 1, NOW()),
(4, '蔡司 1.67 单光 钻立方',        '蔡司',   'LENS',  '/api/trade/images/lens-zeiss.jpg', 1, NOW()),
(5, '明月 1.56 常规 单光',          '明月',   'LENS',  '/api/trade/images/lens-mingyue.jpg', 1, NOW());

INSERT INTO product_sku (id, spu_id, sku_code, spec, refractive_index, price, status) VALUES
(1, 1, 'FRAME-BLON-BJ1234',        '52□18-145',       NULL,   890.00,  1),
(2, 2, 'FRAME-MOLSION-MJ5678',     '54□17-142',       NULL,   420.00,  1),
(3, 3, 'LENS-ESSILOR-A4-160-350',  '-3.50/-1.25',     '1.60', 680.00,  1),
(4, 3, 'LENS-ESSILOR-A4-160-325',  '-3.25/-0.75',     '1.60', 680.00,  1),
(5, 4, 'LENS-ZEISS-167-400',       '-4.00/-1.00',     '1.67', 1280.00, 1),
(6, 5, 'LENS-MINGYUE-156-250',     '-2.50/-0.50',     '1.56', 260.00,  1),
(7, 5, 'LENS-MINGYUE-156-500',     '-5.00/-1.00',     '1.56', 260.00,  1);
