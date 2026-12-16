-- =========================================================
-- 积分流水幂等：给 (member_id, biz_no) 加唯一键
--
-- 背景：earnPoints / redeemPoints 是「先查流水，再改余额 + 写流水」。
-- 并发下两个请求可能都查不到流水，导致同一业务单号重复返分/重复扣分。
-- 本脚本先清理历史重复（同一 member_id + biz_no 只保留 MIN(id)），
-- 再补唯一键，由数据库兜住并发重复。
-- biz_no 为 NULL 的历史行（人工调账）不参与去重；MySQL 唯一键也允许多个 NULL。
--
-- 本脚本可重复执行：索引已存在时跳过 ALTER。
-- =========================================================

USE ml_user;

-- 1) 清理重复：同一 (member_id, biz_no) 只保留最早一条
DELETE pl
FROM point_log pl
INNER JOIN (
    SELECT member_id, biz_no, MIN(id) AS keep_id
    FROM point_log
    WHERE biz_no IS NOT NULL
    GROUP BY member_id, biz_no
    HAVING COUNT(*) > 1
) d ON pl.member_id = d.member_id
   AND pl.biz_no = d.biz_no
   AND pl.id <> d.keep_id;

-- 2) 索引不存在时才加，保证脚本可重复执行
SET @has_uk_member_biz := (
    SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = 'ml_user'
      AND TABLE_NAME = 'point_log'
      AND INDEX_NAME = 'uk_member_biz'
);

SET @ddl := IF(@has_uk_member_biz = 0,
    'ALTER TABLE ml_user.point_log ADD UNIQUE KEY uk_member_biz (member_id, biz_no)',
    'DO 0');

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
