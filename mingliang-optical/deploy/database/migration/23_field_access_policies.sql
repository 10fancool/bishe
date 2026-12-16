-- =========================================================
-- v1.2 第五批：验光敏感字段按岗位配置披露策略
-- =========================================================

USE ml_store;

CREATE TABLE IF NOT EXISTS field_access_policy (
    id              BIGINT PRIMARY KEY AUTO_INCREMENT,
    business_object VARCHAR(32) NOT NULL,
    role_code       VARCHAR(64) NOT NULL,
    access_level    VARCHAR(16) NOT NULL COMMENT 'FULL / MASKED / HIDDEN',
    version         INT NOT NULL DEFAULT 1,
    updated_by      VARCHAR(64),
    update_time     DATETIME,
    UNIQUE KEY uk_object_role (business_object, role_code)
) ENGINE = InnoDB COMMENT '业务对象字段披露策略';

CREATE TABLE IF NOT EXISTS field_policy_change (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    policy_id   BIGINT,
    role_code   VARCHAR(64) NOT NULL,
    old_level   VARCHAR(16),
    new_level   VARCHAR(16) NOT NULL,
    version     INT NOT NULL,
    changed_by  VARCHAR(64),
    reason      VARCHAR(200) NOT NULL,
    create_time DATETIME,
    KEY idx_policy_time (policy_id, create_time)
) ENGINE = InnoDB COMMENT '字段披露策略变更历史';

INSERT IGNORE INTO field_access_policy
    (business_object, role_code, access_level, version, updated_by, update_time)
VALUES
    ('OPTIMETRY', 'CONSUMER',  'FULL',   1, 'system', NOW()),
    ('OPTIMETRY', 'OPTOMETRY', 'FULL',   1, 'system', NOW()),
    ('OPTIMETRY', 'STORE_MGR', 'FULL',   1, 'system', NOW()),
    ('OPTIMETRY', 'QC',        'FULL',   1, 'system', NOW()),
    ('OPTIMETRY', 'SALES',     'MASKED', 1, 'system', NOW()),
    ('OPTIMETRY', 'LAB',       'MASKED', 1, 'system', NOW()),
    ('OPTIMETRY', 'HQ_OPS',    'MASKED', 1, 'system', NOW()),
    ('OPTIMETRY', 'SYS_ADMIN', 'HIDDEN', 1, 'system', NOW());
