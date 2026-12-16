-- =========================================================
-- 门店库：门店、验光师、号源、预约、验光单
-- =========================================================
CREATE DATABASE IF NOT EXISTS ml_store DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE ml_store;

CREATE TABLE IF NOT EXISTS store (
    id             BIGINT PRIMARY KEY AUTO_INCREMENT,
    name           VARCHAR(128) NOT NULL,
    city           VARCHAR(64),
    address        VARCHAR(255),
    phone          VARCHAR(32),
    business_hours VARCHAR(64),
    status         TINYINT DEFAULT 1,
    create_time    DATETIME
) ENGINE = InnoDB COMMENT '门店';

CREATE TABLE IF NOT EXISTS optometrist (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    store_id    BIGINT NOT NULL,
    name        VARCHAR(64) NOT NULL,
    title       VARCHAR(64),
    years       INT,
    tags        VARCHAR(255) COMMENT '擅长方向，逗号分隔',
    status      TINYINT DEFAULT 1,
    create_time DATETIME,
    KEY idx_store (store_id)
) ENGINE = InnoDB COMMENT '验光师';

CREATE TABLE IF NOT EXISTS schedule_slot (
    id             BIGINT PRIMARY KEY AUTO_INCREMENT,
    store_id       BIGINT NOT NULL,
    optometrist_id BIGINT NOT NULL,
    work_date      DATE   NOT NULL,
    start_time     TIME   NOT NULL,
    end_time       TIME   NOT NULL,
    capacity       INT    DEFAULT 1,
    booked         INT    DEFAULT 0,
    status         TINYINT DEFAULT 1,
    UNIQUE KEY uk_opt_date_time (optometrist_id, work_date, start_time),
    KEY idx_date (work_date)
) ENGINE = InnoDB COMMENT '号源';

CREATE TABLE IF NOT EXISTS appointment (
    id              BIGINT PRIMARY KEY AUTO_INCREMENT,
    appointment_no  VARCHAR(32) NOT NULL,
    member_id       BIGINT NOT NULL,
    store_id        BIGINT NOT NULL,
    optometrist_id  BIGINT NOT NULL,
    slot_id         BIGINT NOT NULL,
    appoint_date    DATE,
    start_time      TIME,
    status          VARCHAR(32) DEFAULT 'BOOKED' COMMENT 'BOOKED/ARRIVED/FINISHED/CANCELLED',
    create_time     DATETIME,
    UNIQUE KEY uk_no (appointment_no),
    KEY idx_member (member_id)
) ENGINE = InnoDB COMMENT '预约';

CREATE TABLE IF NOT EXISTS optometry_record (
    id             BIGINT PRIMARY KEY AUTO_INCREMENT,
    record_no      VARCHAR(32) NOT NULL,
    member_id      BIGINT NOT NULL,
    store_id       BIGINT,
    optometrist_id BIGINT,
    exam_date      DATE NOT NULL,

    od_sph  DECIMAL(5,2) COMMENT '右眼球镜',
    od_cyl  DECIMAL(5,2) COMMENT '右眼柱镜',
    od_axis INT          COMMENT '右眼轴位 0-180',
    od_add  DECIMAL(4,2) COMMENT '右眼下加光',
    od_va   VARCHAR(16)  COMMENT '右眼矫正视力',

    os_sph  DECIMAL(5,2),
    os_cyl  DECIMAL(5,2),
    os_axis INT,
    os_add  DECIMAL(4,2),
    os_va   VARCHAR(16),

    pd     DECIMAL(5,2) COMMENT '瞳距 mm',
    ph_od  DECIMAL(5,2) COMMENT '右眼瞳高',
    ph_os  DECIMAL(5,2) COMMENT '左眼瞳高',
    iop_od DECIMAL(5,2) COMMENT '右眼眼压',
    iop_os DECIMAL(5,2),

    exam_type  VARCHAR(32) COMMENT '电脑验光/综合验光仪/主觉插片',
    remark     VARCHAR(500),
    create_time DATETIME,

    UNIQUE KEY uk_record_no (record_no),
    KEY idx_member_date (member_id, exam_date)
) ENGINE = InnoDB COMMENT '验光单';

-- ---------- 初始化数据 ----------

INSERT INTO store (id, name, city, address, phone, business_hours, status, create_time) VALUES
(1, '明亮视光 · 中华城店',   '厦门', '思明区思明南路 195 号 中华城 3F',  '0592-2118123', '10:00-21:00', 1, NOW()),
(2, '明亮视光 · SM广场店',   '厦门', '湖里区嘉禾路 468 号 SM城市广场 2F', '0592-5588123', '09:30-21:30', 1, NOW()),
(3, '明亮视光 · 集美万达店', '厦门', '集美区银江路 137 号 万达广场 1F',   '0592-6088123', '10:00-20:30', 1, NOW());

INSERT INTO optometrist (id, store_id, name, title, years, tags, status, create_time) VALUES
(1, 1, '李静', '高级验光师', 12, '青少年近视防控,渐进多焦点', 1, NOW()),
(2, 1, '王磊', '国家二级',   8,  '高度近视,屈光参差',        1, NOW()),
(3, 1, '陈曦', '国家三级',   5,  '儿童验光,视功能训练',      1, NOW()),
(4, 2, '赵敏', '高级验光师', 10, '渐进多焦点,干眼',          1, NOW());

-- 今日与明日的号源（李静）
INSERT INTO schedule_slot (store_id, optometrist_id, work_date, start_time, end_time, capacity, booked, status) VALUES
(1, 1, CURDATE(),                        '14:00:00', '14:30:00', 1, 0, 1),
(1, 1, CURDATE(),                        '14:30:00', '15:00:00', 1, 0, 1),
(1, 1, CURDATE(),                        '15:00:00', '15:30:00', 1, 0, 1),
(1, 1, CURDATE(),                        '15:30:00', '16:00:00', 1, 1, 1),
(1, 1, DATE_ADD(CURDATE(), INTERVAL 1 DAY), '14:00:00', '14:30:00', 1, 0, 1),
(1, 1, DATE_ADD(CURDATE(), INTERVAL 1 DAY), '15:00:00', '15:30:00', 1, 0, 1),
(1, 1, DATE_ADD(CURDATE(), INTERVAL 1 DAY), '16:00:00', '16:30:00', 1, 0, 1),
(1, 1, DATE_ADD(CURDATE(), INTERVAL 1 DAY), '16:30:00', '17:00:00', 1, 0, 1);

-- 给王磊也排一班，方便演示多验光师
INSERT INTO schedule_slot (store_id, optometrist_id, work_date, start_time, end_time, capacity, booked, status) VALUES
(1, 2, CURDATE(),                        '10:00:00', '10:30:00', 1, 0, 1),
(1, 2, CURDATE(),                        '10:30:00', '11:00:00', 1, 0, 1),
(1, 2, DATE_ADD(CURDATE(), INTERVAL 1 DAY), '10:00:00', '10:30:00', 1, 0, 1);

-- 历史验光记录：便于演示"屈光发育"与历史对比
INSERT INTO optometry_record
(record_no, member_id, store_id, optometrist_id, exam_date,
 od_sph, od_cyl, od_axis, od_va, os_sph, os_cyl, os_axis, os_va,
 pd, ph_od, ph_os, iop_od, iop_os, exam_type, remark, create_time) VALUES
('RX202411080001', 1, 1, 1, '2024-11-08',
 -3.00, -0.75, 178, '1.0', -2.75, -0.50, 3, '1.0',
 63.0, 24.0, 23.5, 16.0, 15.8, '综合验光仪', '初诊，建议每年复查', NOW()),
('RX202511080002', 1, 1, 1, '2025-11-08',
 -3.25, -1.00, 176, '1.0', -3.00, -0.75, 4, '1.0',
 63.5, 24.0, 23.5, 16.2, 15.9, '综合验光仪', '右眼增长 0.25D，注意用眼', NOW());
