-- =========================================================
-- 轨迹补发起人：回答「这条对话是谁问的、以什么身份问的、是不是模型兜底」
--
-- 背景：agent_trace 原先只有 session_id / question / answer / tool_calls，
-- 出问题时无法追责到具体账号，也做不到「顾客只能看到自己的对话」。
-- 与需求 FR-AI-02（轨迹含用户身份）和 FR-AI-07（按原账号范围校验）对齐。
--
-- 本脚本可重复执行。
-- =========================================================

USE ml_agent;

SET @has_user_id := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'ml_agent' AND TABLE_NAME = 'agent_trace' AND COLUMN_NAME = 'user_id'
);

SET @ddl := IF(@has_user_id = 0,
    'ALTER TABLE agent_trace
        ADD COLUMN user_id   BIGINT NULL COMMENT ''发起对话的登录账号'' AFTER session_id,
        ADD COLUMN member_id BIGINT NULL COMMENT ''权益会员：顾客本人或代客的顾客'' AFTER user_id,
        ADD COLUMN roles     VARCHAR(128) NULL COMMENT ''发起时的角色快照，逗号分隔'' AFTER member_id,
        ADD COLUMN fallback  TINYINT NOT NULL DEFAULT 0 COMMENT ''1=规则兜底'' AFTER success',
    'DO 0');

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 按「人」和「会话」检索的索引，支撑消息中心与审计抽查
SET @has_idx := (
    SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = 'ml_agent' AND TABLE_NAME = 'agent_trace' AND INDEX_NAME = 'idx_trace_member'
);
SET @sql_idx := IF(@has_idx = 0,
    'ALTER TABLE agent_trace ADD INDEX idx_trace_member (member_id, create_time)',
    'DO 0');
PREPARE stmt2 FROM @sql_idx;
EXECUTE stmt2;
DEALLOCATE PREPARE stmt2;
