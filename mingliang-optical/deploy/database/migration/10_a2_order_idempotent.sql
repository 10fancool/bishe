-- =========================================================
-- A2 库存闭环：下单幂等 + 库存流水口径
-- 可重复执行（IF NOT EXISTS）
-- =========================================================

USE ml_trade;

CREATE TABLE IF NOT EXISTS order_request (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    request_id  VARCHAR(64) NOT NULL COMMENT '前端生成的请求号，用于挡重复提交',
    order_no    VARCHAR(32) NOT NULL,
    create_time DATETIME,
    UNIQUE KEY uk_request_id (request_id)
) ENGINE = InnoDB COMMENT '下单幂等表';

-- 超时回收要用到「状态 + 创建时间」的组合查询
-- 若索引已存在会报 1061，可忽略
CREATE INDEX idx_status_create ON order_main (status, create_time);
