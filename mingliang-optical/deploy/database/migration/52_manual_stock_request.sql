USE ml_inventory;
CREATE TABLE IF NOT EXISTS manual_stock_request (
    biz_no VARCHAR(64) NOT NULL PRIMARY KEY,
    request_hash CHAR(64) CHARACTER SET ascii NULL COMMENT '旧流水缺少原始请求，空值表示只允许人工核对',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

INSERT INTO manual_stock_request (biz_no)
SELECT DISTINCT TRIM(biz_no) FROM stock_log
WHERE biz_type IN ('INBOUND','OUTBOUND','TRANSFER_IN','TRANSFER_OUT','STOCKTAKE')
  AND biz_no IS NOT NULL AND TRIM(biz_no)<>''
ON DUPLICATE KEY UPDATE request_hash=manual_stock_request.request_hash;

INSERT INTO ml_trade.schema_migration(version_no,description) VALUES(52,'Manual stock request deduplication')
ON DUPLICATE KEY UPDATE version_no=52;
