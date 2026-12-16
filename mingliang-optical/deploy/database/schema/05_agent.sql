-- =========================================================
-- 智能体库：对话轨迹、知识库
-- =========================================================
CREATE DATABASE IF NOT EXISTS ml_agent DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE ml_agent;

CREATE TABLE IF NOT EXISTS agent_trace (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    session_id  VARCHAR(64),
    question    VARCHAR(500),
    answer      VARCHAR(2000),
    tool_calls  TEXT COMMENT '工具调用链 JSON',
    tokens      INT DEFAULT 0,
    latency_ms  BIGINT DEFAULT 0,
    success     TINYINT DEFAULT 1,
    create_time DATETIME,
    KEY idx_session (session_id),
    KEY idx_time (create_time)
) ENGINE = InnoDB COMMENT '对话轨迹，用于复盘与效果评估';

CREATE TABLE IF NOT EXISTS agent_knowledge (
    id         BIGINT PRIMARY KEY AUTO_INCREMENT,
    category   VARCHAR(64) COMMENT '分类：镜片参数/验光常识/售后政策',
    title      VARCHAR(200),
    content    TEXT,
    embedding  TEXT COMMENT '向量，后续接 RAG 用',
    create_time DATETIME
) ENGINE = InnoDB COMMENT '知识库，RAG 阶段使用';

-- ---------- 初始化知识条目（当前走关键词兜底，RAG 阶段再做向量检索）----------
INSERT INTO agent_knowledge (category, title, content, create_time) VALUES
('镜片参数', '折射率怎么选',
 '折射率越高镜片越薄越轻。一般 -3.00D 以内选 1.56；-3.00 ~ -5.00D 选 1.60；-5.00 ~ -8.00D 选 1.67；超过 -8.00D 建议 1.74。高度数配小框效果更明显。', NOW()),
('镜片参数', '1.60 和 1.67 的区别',
 '1.67 比 1.60 折射率更高，同度数下边缘更薄约 15%~20%，价格也更高。中低度数（-4.00D 以内）两者外观差别不大，不必盲目上高折射率。', NOW()),
('镜片参数', '防蓝光镜片',
 '防蓝光膜层可过滤部分 415~455nm 高能短波蓝光，适合长时间使用电子屏幕的人群。底色略偏黄，对色彩要求高的设计类工作需谨慎选择。', NOW()),
('镜片参数', '渐进多焦点镜片',
 '一片镜片上有远、中、近多个光度区域，适合老视人群。需要 3~7 天适应期，初戴可能有轻微晃动感。定制片工期一般 5~7 天。', NOW()),
('验光常识', '验光前要注意什么',
 '验光前 24 小时尽量避免长时间佩戴隐形眼镜，避免熬夜和过度用眼。如实告知验光师既往眼病史、用药史和日常工作场景。', NOW()),
('验光常识', '验光单怎么看',
 'R/OD 表示右眼，L/OS 表示左眼。SPH 球镜（负数为近视），CYL 柱镜（散光），AXIS 轴位（0~180°），PD 瞳距，ADD 下加光。例如 -3.50/-1.25×175 表示近视 350 度、散光 125 度、轴位 175°。', NOW()),
('验光常识', '多久复查一次',
 '成年人建议 12 个月复查一次；儿童青少年处于近视进展期，建议每 3~6 个月复查；出现视物模糊、眼胀头痛应尽快复查。', NOW()),
('配镜服务', '库存片和定制片的区别',
 '库存片是门店常备的常规光度镜片，当天可取；定制片需发往车房加工，工期 5~7 天。超光度范围、渐进多焦点、特殊膜层通常需要定制。', NOW()),
('售后政策', '镜架调修',
 '镜架变形、螺丝松动、鼻托更换等常规调修终身免费。镜片崩边、膜层脱落需返厂判定，非人为损坏在质保期内免费更换。', NOW()),
('售后政策', '取镜需要带什么',
 '到店出示取镜码或报订单号即可，建议本人到店试戴，确认瞳距、镜架松紧和视物舒适度后再离店。', NOW());
