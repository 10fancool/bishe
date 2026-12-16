-- =========================================================
-- 用户库：账号、角色、菜单、会员
-- =========================================================
CREATE DATABASE IF NOT EXISTS ml_user DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE ml_user;

CREATE TABLE IF NOT EXISTS sys_user (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    username    VARCHAR(64)  NOT NULL COMMENT '登录名',
    password    VARCHAR(128) NOT NULL COMMENT '密码，首次登录后自动升级为 BCrypt',
    real_name   VARCHAR(64)  COMMENT '姓名',
    phone       VARCHAR(32)  COMMENT '手机号',
    store_id    BIGINT       COMMENT '所属门店，总部/管理员为空',
    status      TINYINT      DEFAULT 1 COMMENT '1 启用 0 停用',
    create_time DATETIME,
    update_time DATETIME,
    UNIQUE KEY uk_username (username)
) ENGINE = InnoDB COMMENT '员工账号';

CREATE TABLE IF NOT EXISTS sys_role (
    id     BIGINT PRIMARY KEY AUTO_INCREMENT,
    code   VARCHAR(64) NOT NULL COMMENT '权限包编码',
    name   VARCHAR(64) NOT NULL,
    remark VARCHAR(255),
    UNIQUE KEY uk_code (code)
) ENGINE = InnoDB COMMENT '角色（权限包）';

CREATE TABLE IF NOT EXISTS sys_user_role (
    id      BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    UNIQUE KEY uk_user_role (user_id, role_id)
) ENGINE = InnoDB COMMENT '用户-角色多对多，支持一人多岗';

-- 登录会话与 refresh token（与 46_user_sessions.sql 保持一致）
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

CREATE TABLE IF NOT EXISTS sys_menu (
    id        BIGINT PRIMARY KEY AUTO_INCREMENT,
    parent_id BIGINT DEFAULT 0,
    name      VARCHAR(64) NOT NULL,
    path      VARCHAR(128),
    perm      VARCHAR(128) COMMENT '权限标识',
    icon      VARCHAR(64),
    type      TINYINT DEFAULT 1 COMMENT '0 目录 1 菜单 2 按钮',
    sort      INT     DEFAULT 0,
    status    TINYINT DEFAULT 1
) ENGINE = InnoDB COMMENT '菜单';

CREATE TABLE IF NOT EXISTS sys_role_menu (
    id      BIGINT PRIMARY KEY AUTO_INCREMENT,
    role_id BIGINT NOT NULL,
    menu_id BIGINT NOT NULL,
    UNIQUE KEY uk_role_menu (role_id, menu_id)
) ENGINE = InnoDB COMMENT '角色-菜单';

CREATE TABLE IF NOT EXISTS member (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    phone       VARCHAR(32) NOT NULL,
    name        VARCHAR(64),
    level       VARCHAR(32) DEFAULT '普通',
    points      INT         DEFAULT 0,
    store_id    BIGINT COMMENT '开卡门店',
    create_time DATETIME,
    UNIQUE KEY uk_phone (phone)
) ENGINE = InnoDB COMMENT '会员';

-- ---------- 初始化数据 ----------

INSERT INTO sys_role (id, code, name, remark) VALUES
(1, 'SYS_ADMIN',  '系统管理员', '全部权限'),
(2, 'HQ_OPS',     '总部运营',   '全部门店数据'),
(3, 'STORE_MGR',  '店长',       '本门店全部业务'),
(4, 'OPTOMETRY',  '验光师',     '验光建档'),
(5, 'LAB',        '加工技师',   '加工工序'),
(6, 'QC',         '质检员',     '质检与复核'),
(7, 'SALES',      '店员',       '接待、下单、核销'),
(8, 'CONSUMER',   '消费者',     '仅本人数据');

INSERT INTO sys_menu (id, parent_id, name, path, perm, icon, type, sort) VALUES
(1,  0, '工作台',   '/dashboard',        'dashboard:view',      'dash',  1, 1),
(2,  0, '门店管理', '/store/list',       'store:list',          'store', 1, 2),
(3,  0, '排班预约', '/store/schedule',   'schedule:list',       'cal',   1, 3),
(4,  0, '验光建档', '/optometry/list',   'optometry:list',      'eye',   1, 4),
(5,  0, '商品管理', '/trade/product',    'product:list',        'bag',   1, 5),
(6,  0, '订单管理', '/trade/order',      'order:list',          'list',  1, 6),
(7,  0, '库存查询', '/inventory/list',   'inventory:list',      'box',   1, 7),
(8,  0, '加工中心', '/lab/board',        'lab:board',           'lab',   1, 8),
(9,  0, '营收报表', '/report',           'report:view',         'chart', 1, 9),
(10, 0, '系统管理', '/system',           'system:view',         'cog',   0, 10),
(11, 10,'用户管理', '/system/user',      'system:user:list',    'user',  1, 11),
(12, 10,'角色管理', '/system/role',      'system:role:list',    'role',  1, 12);

-- 管理员：全部菜单
INSERT INTO sys_role_menu (role_id, menu_id) VALUES
(1,1),(1,2),(1,3),(1,4),(1,5),(1,6),(1,7),(1,8),(1,9),(1,10),(1,11),(1,12);

-- 总部运营：除系统管理外全部
INSERT INTO sys_role_menu (role_id, menu_id) VALUES
(2,1),(2,2),(2,3),(2,4),(2,5),(2,6),(2,7),(2,8),(2,9);

-- 店长：门店范围内全部
INSERT INTO sys_role_menu (role_id, menu_id) VALUES
(3,1),(3,2),(3,3),(3,4),(3,6),(3,7),(3,8),(3,9);

-- 验光师：验光 + 加工（兼岗）
INSERT INTO sys_role_menu (role_id, menu_id) VALUES
(4,1),(4,4),(4,8);

-- 加工技师
INSERT INTO sys_role_menu (role_id, menu_id) VALUES
(5,1),(5,8);

-- 质检员
INSERT INTO sys_role_menu (role_id, menu_id) VALUES
(6,1),(6,8);

-- 店员
INSERT INTO sys_role_menu (role_id, menu_id) VALUES
(7,1),(7,3),(7,6),(7,7);

-- 演示账号：密码统一 123456（明文，首次登录后服务端自动转 BCrypt）
INSERT INTO sys_user (id, username, password, real_name, phone, store_id, status, create_time) VALUES
(1, 'admin',     '123456', '系统管理员', '13900000001', NULL, 1, NOW()),
(2, 'manager01', '123456', '张敏',      '13900000002', 1,    1, NOW()),
(3, 'opto01',    '123456', '李静',      '13900000003', 1,    1, NOW()),
(4, 'sales01',   '123456', '王芳',      '13900000004', 1,    1, NOW());

INSERT INTO sys_user_role (user_id, role_id) VALUES
(1,1),(1,2),
(2,3),
(3,4),(3,5),(3,6),   -- 验收光师兼加工兼质检，验证一人多岗
(4,7);

INSERT INTO member (id, phone, name, level, points, store_id, create_time) VALUES
(1, '13800138001', '张明', '金卡', 1280, 1, NOW()),
(2, '13800138002', '李婉', '银卡', 640,  1, NOW()),
(3, '13800138003', '王浩', '普通', 120,  1, NOW());
