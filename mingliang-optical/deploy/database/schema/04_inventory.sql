-- =========================================================
-- 库存库：库存与流水
-- 可用量 = qty - locked，锁定靠条件更新保证不超卖
-- =========================================================
CREATE DATABASE IF NOT EXISTS ml_inventory DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE ml_inventory;

CREATE TABLE IF NOT EXISTS inventory (
    id       BIGINT PRIMARY KEY AUTO_INCREMENT,
    sku_id   BIGINT NOT NULL,
    sku_name VARCHAR(128),
    store_id BIGINT NOT NULL,
    qty      INT DEFAULT 0 COMMENT '在库数量',
    locked   INT DEFAULT 0 COMMENT '已锁定数量',
    warn_threshold INT NOT NULL DEFAULT 5 COMMENT '库存紧张预警阈值',
    version  INT DEFAULT 0 COMMENT '乐观锁版本',
    UNIQUE KEY uk_sku_store (sku_id, store_id),
    KEY idx_store (store_id)
) ENGINE = InnoDB COMMENT '门店库存';

CREATE TABLE IF NOT EXISTS stock_log (
    id         BIGINT PRIMARY KEY AUTO_INCREMENT,
    sku_id     BIGINT NOT NULL,
    store_id   BIGINT NOT NULL,
    biz_type   VARCHAR(16) COMMENT 'LOCK / RELEASE / CONFIRM / INBOUND / OUTBOUND / TRANSFER_IN / TRANSFER_OUT / STOCKTAKE',
    biz_no     VARCHAR(64) COMMENT '订单号 / 调拨单号 / 盘点单号',
    change_qty INT,
    before_qty INT,
    after_qty  INT,
    operator_user_id BIGINT COMMENT '操作账号',
    operator_name VARCHAR(64) COMMENT '操作人',
    remark     VARCHAR(255) COMMENT '操作原因（出库/调拨/盘点必填）',
    create_time DATETIME,
    KEY idx_biz_no (biz_no)
) ENGINE = InnoDB COMMENT '库存流水';

-- ---------- 初始化数据（sku 与交易库保持一致）----------
INSERT INTO inventory (sku_id, sku_name, store_id, qty, locked, version) VALUES
(1, '暴龙 BJ1234 纯钛全框 52□18-145',      1, 6,  1, 0),
(2, '陌森 MJ5678 TR90 54□17-142',          1, 8,  0, 0),
(3, '依视路 钻晶A4 1.60 -3.50/-1.25',      1, 6,  1, 0),
(4, '依视路 钻晶A4 1.60 -3.25/-0.75',      1, 4,  2, 0),
(5, '蔡司 1.67 单光 -4.00/-1.00',          1, 2,  0, 0),
(6, '明月 1.56 常规 -2.50/-0.50',          1, 18, 3, 0),
(7, '明月 1.56 常规 -5.00/-1.00',          1, 7,  0, 0);
