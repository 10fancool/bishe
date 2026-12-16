-- =========================================================
-- 登录会话与 refresh token
-- 可重复执行
-- =========================================================
USE ml_user;

CREATE TABLE IF NOT EXISTS sys_user_session (
    id                   BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id              BIGINT NOT NULL,
    session_key          VARCHAR(64) NOT NULL COMMENT '会话标识，写入访问令牌 sid',
    refresh_token_hash   VARCHAR(64) NOT NULL COMMENT 'refresh token 的 SHA-256',
    device_name          VARCHAR(128),
    ip                   VARCHAR(64),
    user_agent           VARCHAR(255),
    create_time          DATETIME,
    last_seen_time       DATETIME,
    expire_time          DATETIME NOT NULL,
    revoked              TINYINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_session_key (session_key),
    KEY idx_user_session (user_id, revoked, expire_time)
) ENGINE = InnoDB COMMENT '用户登录会话';
