-- =========================================================
-- 清理「验收 / 点测」留下的预约残留（只在演示库跑，生产库不要执行！）
--
-- 判定规则：种子预约的 request_id 一定带 demo- 或 stores- 前缀（见 demo.js / stores.js），
-- 其余（含 request_id 为 NULL 的脚本/手工单）都视为测试残留。
--
-- 同时把被删「待就诊」预约占掉的号源名额还回去，避免号源管理里“已约”虚高。
-- 用法：
--   mysql -uroot -proot --default-character-set=utf8mb4 < deploy/seed/cleanup-test-appointments.sql
-- =========================================================
USE ml_store;

START TRANSACTION;

CREATE TEMPORARY TABLE tmp_appt_del (
    id      BIGINT PRIMARY KEY,
    slot_id BIGINT,
    status  VARCHAR(32)
);

INSERT INTO tmp_appt_del (id, slot_id, status)
SELECT id, slot_id, status
FROM appointment
WHERE request_id IS NULL
   OR (request_id NOT LIKE 'demo-%' AND request_id NOT LIKE 'stores-%');

SELECT '待删除预约' AS step_, COUNT(*) AS cnt FROM tmp_appt_del;
SELECT status, COUNT(*) c FROM tmp_appt_del GROUP BY status;

-- 被删掉的“待就诊”预约要把它占的号源名额还回去
UPDATE schedule_slot s
    JOIN (SELECT slot_id, COUNT(*) c FROM tmp_appt_del WHERE status = 'BOOKED' GROUP BY slot_id) t
    ON t.slot_id = s.id
SET s.booked = GREATEST(0, s.booked - t.c);

DELETE ac FROM appointment_change ac JOIN tmp_appt_del d ON d.id = ac.appointment_id;
DELETE a FROM appointment a JOIN tmp_appt_del d ON d.id = a.id;

DROP TEMPORARY TABLE tmp_appt_del;

COMMIT;

SELECT '剩余预约' AS step_, status, COUNT(*) c FROM appointment GROUP BY status;
