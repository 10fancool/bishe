-- Read-only v51 -> v52 gate. Run with preflight.sql. The first four columns must be 1,0,0,0.
-- Raw stock log values never leave MySQL. A blank legacy number cannot be protected automatically.
START TRANSACTION READ ONLY;
SELECT
  (SELECT COUNT(*)=2 AND SUM(version_no IN (50,51))=2 FROM ml_trade.schema_migration) AS exact_v51,
  (SELECT COUNT(*) FROM information_schema.tables
     WHERE table_schema='ml_inventory' AND table_name='manual_stock_request') AS unexpected_registry,
  COUNT(CASE WHEN CHAR_LENGTH(TRIM(biz_no))>64 THEN 1 END) AS oversized_numbers,
  COUNT(CASE WHEN biz_no IS NULL OR TRIM(biz_no)='' THEN 1 END) AS missing_numbers,
  COUNT(DISTINCT NULLIF(TRIM(biz_no),'') COLLATE utf8mb4_general_ci) AS expected_legacy_keys
FROM ml_inventory.stock_log WHERE biz_type IN ('INBOUND','OUTBOUND','TRANSFER_IN','TRANSFER_OUT','STOCKTAKE');
COMMIT;
