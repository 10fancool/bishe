-- =========================================================
-- B5/B6/B7：处方有效期、单眼瞳距、验配提示（fitting_flag）
--
-- B5 老视/渐进多焦点从「患者风险」拆出为「验配提示」：
--    40 岁以上几乎人人需要 ADD，若一律判为高风险强制店长复核，
--    复核队列会被日常处方淹没，质控闸门失效。
--    因此新增 fitting_flag 承载提示，risk_level 只保留真正的患者风险。
--
-- B6 处方有效期：行业常规成人 12 个月，儿童 3–6 个月。
--    没有失效时间就无法阻止「拿两年前的验光单配镜」。
--
-- B7 单眼瞳距：加工必须按单眼定位。注意矛盾——
--    瞳高原本就分左右（ph_od / ph_os），瞳距却只有一个 pd，自相矛盾。
--    pd 保留做兼容与展示，pd_od / pd_os 为加工依据。
--
-- 本脚本可重复执行。
-- =========================================================

USE ml_store;

SET @has_valid := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'optometry_record' AND COLUMN_NAME = 'valid_until'
);

SET @ddl := IF(@has_valid = 0,
    'ALTER TABLE optometry_record
        ADD COLUMN valid_until  DATE NULL COMMENT ''处方失效日期'' AFTER exam_date,
        ADD COLUMN pd_od        DECIMAL(5,2) NULL COMMENT ''右眼单眼瞳距(mm)'' AFTER pd,
        ADD COLUMN pd_os        DECIMAL(5,2) NULL COMMENT ''左眼单眼瞳距(mm)'' AFTER pd_od,
        ADD COLUMN fitting_flag VARCHAR(255) NULL COMMENT ''验配提示（不走审批，如老视/渐进）'' AFTER risk_reason',
    'DO 0');

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 存量数据回填：未设置的按验光日 +12 个月
UPDATE optometry_record
SET valid_until = DATE_ADD(exam_date, INTERVAL 12 MONTH)
WHERE valid_until IS NULL;

-- 存量数据回填：双眼对称，单眼瞳距取一半
UPDATE optometry_record
SET pd_od = ROUND(pd / 2, 2), pd_os = ROUND(pd / 2, 2)
WHERE pd IS NOT NULL AND (pd_od IS NULL OR pd_os IS NULL);

-- 存量数据：只有 ADD 的处方，原来被判成 HIGH，回填为验配提示
UPDATE optometry_record
SET fitting_flag = '老视/渐进多焦点：验配需确认瞳高与前倾角',
    risk_level = CASE WHEN risk_reason IN ('渐进多焦点 / 老视处方') THEN 'NORMAL' ELSE risk_level END,
    risk_reason = CASE WHEN risk_reason = '渐进多焦点 / 老视处方' THEN NULL ELSE risk_reason END,
    review_status = CASE WHEN risk_reason = '渐进多焦点 / 老视处方' THEN 'NOT_REQUIRED' ELSE review_status END
WHERE od_add IS NOT NULL AND risk_reason = '渐进多焦点 / 老视处方';

-- 按失效日期检索的索引，供下单校验与复查提醒使用
SET @has_idx := (
    SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = 'ml_store' AND TABLE_NAME = 'optometry_record' AND INDEX_NAME = 'idx_rx_valid'
);
SET @sql_idx := IF(@has_idx = 0,
    'ALTER TABLE optometry_record ADD INDEX idx_rx_valid (member_id, valid_until)',
    'DO 0');
PREPARE stmt2 FROM @sql_idx;
EXECUTE stmt2;
DEALLOCATE PREPARE stmt2;
