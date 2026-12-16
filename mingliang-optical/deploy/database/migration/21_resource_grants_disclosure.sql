-- =========================================================
-- v1.2 第三批：单据级临时授权
-- 授权在下一次请求生效，到期或撤销后立即失效
-- =========================================================

USE ml_user;

CREATE TABLE IF NOT EXISTS sys_resource_grant (
    id            BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id       BIGINT NOT NULL,
    permission    VARCHAR(64) NOT NULL COMMENT '动作，例如 RX_REVIEW',
    resource_type VARCHAR(64) NOT NULL COMMENT '资源，例如 OPTIMETRY',
    resource_id   BIGINT NOT NULL,
    store_id      BIGINT NOT NULL,
    valid_from    DATETIME NOT NULL,
    expire_at     DATETIME NOT NULL,
    reason        VARCHAR(200) NOT NULL,
    granted_by    VARCHAR(64),
    status        TINYINT NOT NULL DEFAULT 1 COMMENT '1 生效 0 已撤销',
    create_time   DATETIME,
    KEY idx_user_active (user_id, status, expire_at),
    KEY idx_resource (resource_type, resource_id)
) ENGINE = InnoDB COMMENT '单据级临时授权';
