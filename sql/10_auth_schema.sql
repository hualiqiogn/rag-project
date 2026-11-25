-- ============================================================================
--  10_auth_schema.sql —— rag_auth 库（认证与权限）
--  归属服务：rag-auth :8081
--
--  ┌─────────────────────────────────────────────────────────────────────┐
--  │ 全库字段约定（所有模块的表都遵守，不许各写各的）                       │
--  ├─────────────────────────────────────────────────────────────────────┤
--  │ 主键      id BIGINT AUTO_INCREMENT                                   │
--  │ 审计字段  create_by / create_time / update_by / update_time          │
--  │ 逻辑删除  deleted TINYINT，0=未删 1=已删（MyBatis-Plus 全局配置已指） │
--  │ 状态      status TINYINT，0=正常 1=禁用/停用                          │
--  │ 排序      sort INT，值越小越靠前                                      │
--  │ 外键      一律不建物理外键，只建索引 + 注释说明逻辑关联               │
--  │ 时间      DATETIME，不用 TIMESTAMP（TIMESTAMP 有 2038 年上限）        │
--  └─────────────────────────────────────────────────────────────────────┘
--
--  【为什么不建物理外键】
--  1. 微服务拆库后，跨库外键根本建不了（用户表在 rag_auth，文档表在 PG）；
--  2. 外键会让插入顺序、批量导入、后期归档都变麻烦，高并发下还容易死锁；
--  3. 业务正确性由 Service 层保证，不靠数据库"看住"。
--  代价是脏数据要靠代码和定时校对，这一点讲课时要说清，别让学生以为外键无用。
-- ============================================================================

USE `rag_auth`;

-- ---------------------------------------------------------------------------
-- 1. 部门表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `sys_dept`;
CREATE TABLE `sys_dept` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '部门ID',
    `parent_id`   BIGINT       NOT NULL DEFAULT 0      COMMENT '父部门ID，0=根部门',
    `ancestors`   VARCHAR(500) NOT NULL DEFAULT ''     COMMENT '祖级路径，如 0,100,101（查子孙部门靠它，一条 like 搞定）',
    `dept_name`   VARCHAR(50)  NOT NULL                COMMENT '部门名称',
    `sort`        INT          NOT NULL DEFAULT 0      COMMENT '显示顺序',
    `leader`      VARCHAR(50)           DEFAULT NULL   COMMENT '负责人',
    `phone`       VARCHAR(20)           DEFAULT NULL   COMMENT '联系电话',
    `email`       VARCHAR(100)          DEFAULT NULL   COMMENT '邮箱',
    `status`      TINYINT      NOT NULL DEFAULT 0      COMMENT '状态：0正常 1停用',
    `deleted`     TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`   BIGINT                DEFAULT NULL   COMMENT '创建人ID',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`   BIGINT                DEFAULT NULL   COMMENT '更新人ID',
    `update_time` DATETIME              DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_parent_id` (`parent_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '部门表';

-- ---------------------------------------------------------------------------
-- 2. 用户表（整个系统最核心的一张表）
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `sys_user`;
CREATE TABLE `sys_user` (
    `id`               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '用户ID',
    `username`         VARCHAR(50)  NOT NULL                COMMENT '登录账号（唯一）',
    `user_type`        TINYINT      NOT NULL DEFAULT 1      COMMENT '用户类型：1后台管理用户 2前台注册用户',
    `password`         VARCHAR(100) NOT NULL                COMMENT 'BCrypt 密文，60 位，$2a$ 开头（不可逆，不可解密）',
    `nickname`         VARCHAR(50)  NOT NULL                COMMENT '昵称（界面显示用）',
    `avatar`           VARCHAR(255)          DEFAULT NULL   COMMENT '头像地址',
    `email`            VARCHAR(100)          DEFAULT NULL   COMMENT '邮箱',
    `phone`            VARCHAR(20)           DEFAULT NULL   COMMENT '手机号',
    `gender`           TINYINT      NOT NULL DEFAULT 0      COMMENT '性别：0未知 1男 2女',
    `dept_id`          BIGINT                DEFAULT NULL   COMMENT '所属部门ID（逻辑关联 sys_dept.id）',
    `status`           TINYINT      NOT NULL DEFAULT 0      COMMENT '状态：0正常 1禁用（1 时禁止登录）',
    `login_fail_count` TINYINT      NOT NULL DEFAULT 0      COMMENT '连续登录失败次数（达阈值则锁定）',
    `lock_until`       DATETIME              DEFAULT NULL   COMMENT '锁定到期时间，NULL=未锁定',
    `last_login_time`  DATETIME              DEFAULT NULL   COMMENT '最后登录时间',
    `last_login_ip`    VARCHAR(64)           DEFAULT NULL   COMMENT '最后登录IP',
    `pwd_update_time`  DATETIME              DEFAULT NULL   COMMENT '密码最后修改时间（用于"密码过期"策略）',
    `remark`           VARCHAR(500)          DEFAULT NULL   COMMENT '备注',
    `deleted`          TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`        BIGINT                DEFAULT NULL   COMMENT '创建人ID',
    `create_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`        BIGINT                DEFAULT NULL   COMMENT '更新人ID',
    `update_time`      DATETIME              DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`),
    KEY `idx_user_type` (`user_type`),
    KEY `idx_dept_id` (`dept_id`),
    KEY `idx_phone` (`phone`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户表';

-- 【课堂强调】uk_username 必须是唯一索引，不能只在 Service 里查一下再插入。
-- 并发下"先查后插"必然出现两条同名记录，这是最经典的并发漏洞。

-- ---------------------------------------------------------------------------
-- 3. 角色表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `sys_role`;
CREATE TABLE `sys_role` (
    `id`          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '角色ID',
    `role_name`   VARCHAR(50) NOT NULL                COMMENT '角色名称，如 超级管理员',
    `role_key`    VARCHAR(50) NOT NULL                COMMENT '角色标识，如 ADMIN / USER（代码里判断用这个，不用中文名）',
    `data_scope`  TINYINT     NOT NULL DEFAULT 3      COMMENT '数据范围：1全部 2本部门 3仅本人',
    `sort`        INT         NOT NULL DEFAULT 0      COMMENT '显示顺序',
    `status`      TINYINT     NOT NULL DEFAULT 0      COMMENT '状态：0正常 1停用',
    `remark`      VARCHAR(500)         DEFAULT NULL   COMMENT '备注',
    `deleted`     TINYINT     NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`   BIGINT               DEFAULT NULL   COMMENT '创建人ID',
    `create_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`   BIGINT               DEFAULT NULL   COMMENT '更新人ID',
    `update_time` DATETIME             DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_role_key` (`role_key`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '角色表';

-- 【课堂强调】为什么要 role_key 而不直接用 role_name？
-- 中文名随时能改（"超级管理员"改成"系统管理员"），代码里 if 判断必须依赖稳定标识。

-- ---------------------------------------------------------------------------
-- 4. 用户-角色关联表（多对多）
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `sys_user_role`;
CREATE TABLE `sys_user_role` (
    `user_id` BIGINT NOT NULL COMMENT '用户ID',
    `role_id` BIGINT NOT NULL COMMENT '角色ID',
    PRIMARY KEY (`user_id`, `role_id`),
    KEY `idx_role_id` (`role_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户角色关联表';

-- 【课堂强调】这是纯关联表：没有 id、没有审计字段、没有逻辑删除。
-- 主键用 (user_id, role_id) 复合主键，天然防重复授权。
-- 反向查询（"这个角色下有哪些人"）必须给 role_id 单独建索引，否则全表扫。

-- ---------------------------------------------------------------------------
-- 5. 菜单/权限表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `sys_menu`;
CREATE TABLE `sys_menu` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '菜单ID',
    `parent_id`   BIGINT       NOT NULL DEFAULT 0      COMMENT '父菜单ID，0=顶级',
    `menu_name`   VARCHAR(50)  NOT NULL                COMMENT '菜单名称',
    `menu_type`   CHAR(1)      NOT NULL DEFAULT 'C'    COMMENT '类型：M目录 C菜单 F按钮',
    `path`        VARCHAR(200)          DEFAULT NULL   COMMENT '路由地址，如 /admin/model（前端 router 的 path）',
    `component`   VARCHAR(255)          DEFAULT NULL   COMMENT '前端组件路径（本项目用静态路由，此列留作动态路由扩展）',
    `perms`       VARCHAR(100)          DEFAULT NULL   COMMENT '权限标识，如 ai:model:add（@PreAuthorize 用）',
    `icon`        VARCHAR(100)          DEFAULT NULL   COMMENT '菜单图标（Element Plus 图标名）',
    `sort`        INT          NOT NULL DEFAULT 0      COMMENT '显示顺序',
    `visible`     TINYINT      NOT NULL DEFAULT 0      COMMENT '是否显示：0显示 1隐藏',
    `status`      TINYINT      NOT NULL DEFAULT 0      COMMENT '状态：0正常 1停用',
    `remark`      VARCHAR(500)          DEFAULT NULL   COMMENT '备注',
    `deleted`     TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`   BIGINT                DEFAULT NULL   COMMENT '创建人ID',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`   BIGINT                DEFAULT NULL   COMMENT '更新人ID',
    `update_time` DATETIME              DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_parent_id` (`parent_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '菜单权限表';

-- 【课堂强调】菜单表同时承担两个职责：管"看得见什么"（M/C）和"能点得动什么"（F）。
-- 按钮级权限（F）也是菜单表里的记录，只是 visible 通常设 1 隐藏。
-- 这就是为什么删一个按钮权限要去菜单表删，而不是在角色表里找——学生最容易找错地方。

-- ---------------------------------------------------------------------------
-- 6. 角色-菜单关联表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `sys_role_menu`;
CREATE TABLE `sys_role_menu` (
    `role_id` BIGINT NOT NULL COMMENT '角色ID',
    `menu_id` BIGINT NOT NULL COMMENT '菜单ID',
    PRIMARY KEY (`role_id`, `menu_id`),
    KEY `idx_menu_id` (`menu_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '角色菜单关联表';

-- ---------------------------------------------------------------------------
-- 7. 登录日志
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `sys_login_log`;
CREATE TABLE `sys_login_log` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT COMMENT '日志ID',
    `user_id`    BIGINT               DEFAULT NULL   COMMENT '用户ID（登录失败时可能取不到，为 NULL）',
    `username`   VARCHAR(50)          DEFAULT NULL   COMMENT '登录账号（失败时也要记，方便排查撞库）',
    `ip`         VARCHAR(64)          DEFAULT NULL   COMMENT '登录IP',
    `location`   VARCHAR(100)         DEFAULT NULL   COMMENT '登录地点（教学项目留空，可接第三方 IP 库）',
    `browser`    VARCHAR(100)         DEFAULT NULL   COMMENT '浏览器',
    `os`         VARCHAR(100)         DEFAULT NULL   COMMENT '操作系统',
    `login_status` TINYINT   NOT NULL DEFAULT 0      COMMENT '结果：0成功 1失败（不叫 status，避免和"0正常1禁用"的全局约定混淆）',
    `msg`        VARCHAR(255)         DEFAULT NULL   COMMENT '提示信息，如 密码错误 / 账号已锁定',
    `login_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '登录时间',
    PRIMARY KEY (`id`),
    KEY `idx_username_time` (`username`, `login_time`),
    KEY `idx_login_time` (`login_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '登录日志表';

-- 【课堂强调】日志表故意不加 deleted / update_time：
-- 日志只增不改不删，加了反而给人"可以改"的错觉。表结构要表达业务语义。

-- ---------------------------------------------------------------------------
-- 8. 操作日志
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `sys_oper_log`;
CREATE TABLE `sys_oper_log` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '日志ID',
    `title`          VARCHAR(100)          DEFAULT NULL   COMMENT '模块标题，如 用户管理',
    `business_type`  TINYINT      NOT NULL DEFAULT 0      COMMENT '业务类型：0其它 1新增 2修改 3删除 4查询 5导出',
    `method`         VARCHAR(200)          DEFAULT NULL   COMMENT '方法全名，如 com.qidianit.rag.auth.service.UserService.add()',
    `request_method` VARCHAR(10)           DEFAULT NULL   COMMENT 'HTTP 方法：GET/POST/PUT/DELETE',
    `oper_user_id`   BIGINT                DEFAULT NULL   COMMENT '操作人ID',
    `oper_name`      VARCHAR(50)           DEFAULT NULL   COMMENT '操作人账号',
    `oper_url`       VARCHAR(255)          DEFAULT NULL   COMMENT '请求URL',
    `oper_ip`        VARCHAR(64)           DEFAULT NULL   COMMENT '操作IP',
    `oper_param`     TEXT                  DEFAULT NULL   COMMENT '请求参数（注意脱敏：密码、密钥必须打码）',
    `json_result`    TEXT                  DEFAULT NULL   COMMENT '返回结果（超长需截断）',
    `oper_status`    TINYINT      NOT NULL DEFAULT 0      COMMENT '结果：0成功 1失败',
    `error_msg`      TEXT                  DEFAULT NULL   COMMENT '异常信息',
    `cost_time`      BIGINT       NOT NULL DEFAULT 0      COMMENT '耗时（毫秒）',
    `oper_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
    PRIMARY KEY (`id`),
    KEY `idx_oper_time` (`oper_time`),
    KEY `idx_oper_user_id` (`oper_user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '操作日志表';

-- 【课堂强调】oper_param 里如果直接存登录请求体，明文密码就进日志了。
-- 正确做法是切面里把 password/apiKey 等字段替换成 ******。
-- 这条不是理论——日志泄露导致的事故基本都是这么来的。
