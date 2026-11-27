-- ============================================================================
--  99_init_all_mysql.sql —— MySQL 一键建库（静态快照，生成于 2026-11-03）
--  全新环境只需这一个文件：
--    docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 < sql/99_init_all_mysql.sql
--  由以下脚本按序拼接（改了单个脚本后重新拼接，别只改这份）：
--    00 建库 → 10 auth 表 → 30 ai 表 → 50 auth 种子 → 51 ai 种子
--    → 60/61 菜单 → 71 user_type → 72 字典/公告 → 73 采集权限 → 74 清理+配额
-- ============================================================================

-- 客户端字符集显式声明：否则 Windows 终端 / PowerShell 管道输入中文会变成 ?
-- （服务端库表都是 utf8mb4，但客户端连接字符集默认可能是 gbk）
SET NAMES utf8mb4;

-- ============================================================================
--  Rag 智能知识库助手 —— 00 建库脚本（MySQL 8.0）
--  连接方式：mysql -h 127.0.0.1 -P 3307 -uroot -p123456
--  执行顺序：00 → 10 → 30 →（PG）40 → 50
--
--  【为什么分库不建一个大库】
--  微服务的边界应该体现在数据库上。一个服务一个库，物理上就不可能写出
--  "join 别人的表"这种代码，边界才守得住。网关不连库、mcp-server 不连库，
--  所以 MySQL 这里只有 2 个业务库（PG 的 rag_ingest 由 40 号脚本负责）。
--
--  【库与服务的对应关系】
--    rag_auth  → rag-auth  :8081  登录注册、RBAC、字典、公告
--    rag_ai    → rag-ai    :8083  大模型管理、会话、反馈、MCP、配额
--    (PG) rag_ingest → rag-ingest :8084  知识库、分块、向量、采集
-- ============================================================================

CREATE DATABASE IF NOT EXISTS `rag_auth`
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

CREATE DATABASE IF NOT EXISTS `rag_ai`
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

-- 说明：字符集必须是 utf8mb4。utf8 在 MySQL 里是"残缺版"（最多 3 字节），
-- 存不了 emoji 和部分生僻字，学生填个昵称带 emoji 就会报 1366 错误。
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
-- ============================================================================
--  30_ai_schema.sql —— rag_ai 库（AI 能力与会话）
--  归属服务：rag-ai :8083
--
--  注意本库不含任何向量列。向量只存在于 rag-ingest 的 kb_chunk 表，
--  ai 服务通过 Feign 调 ingest 的检索接口，自己不碰 pgvector。
--  这是刻意的：向量库只该被一个服务持有，否则 embedding 模型一换，
--  两边维度对不上，谁都改不动。
-- ============================================================================

USE `rag_ai`;

-- ---------------------------------------------------------------------------
-- 1. 大模型配置表（后台"大模型管理"的核心表）
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `ai_model`;
CREATE TABLE `ai_model` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '模型ID',
    `model_name`   VARCHAR(100) NOT NULL                COMMENT '显示名称，如 通义千问-Plus',
    `model_code`   VARCHAR(100) NOT NULL                COMMENT '调用名称，如 qwen-plus / text-embedding-v4',
    `provider`     VARCHAR(50)  NOT NULL                COMMENT '厂商：dashscope / ollama / openai 兼容',
    `model_type`   TINYINT      NOT NULL DEFAULT 1      COMMENT '类型：1对话 2向量(Embedding) 3重排(Rerank)',
    `base_url`     VARCHAR(255)          DEFAULT NULL   COMMENT '接口地址，Ollama 本地模型必填',
    `api_key`      VARCHAR(500)          DEFAULT NULL   COMMENT 'API Key 的 AES 密文（绝不放明文、绝不进 Git）',
    `dimension`    INT                   DEFAULT NULL   COMMENT '向量维度，仅 model_type=2 有效（如 1024）',
    `temperature`  DECIMAL(3, 2)         DEFAULT NULL   COMMENT '温度，0.00~2.00，越大越发散',
    `top_p`        DECIMAL(3, 2)         DEFAULT NULL   COMMENT '核采样阈值，0.00~1.00',
    `max_tokens`   INT                   DEFAULT NULL   COMMENT '单次最大输出 token',
    `is_default`   TINYINT      NOT NULL DEFAULT 0      COMMENT '是否默认模型：0否 1是（同类型只有一个默认）',
    `status`       TINYINT      NOT NULL DEFAULT 0      COMMENT '状态：0启用 1停用',
    `sort`         INT          NOT NULL DEFAULT 0      COMMENT '显示顺序',
    `remark`       VARCHAR(500)          DEFAULT NULL   COMMENT '备注',
    `deleted`      TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`    BIGINT                DEFAULT NULL   COMMENT '创建人ID',
    `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`    BIGINT                DEFAULT NULL   COMMENT '更新人ID',
    `update_time`  DATETIME              DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_model` (`provider`, `model_code`, `model_type`),
    KEY `idx_type_default` (`model_type`, `is_default`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '大模型配置表';

-- 【课堂强调】is_default 是"同类型内唯一"，不是全表唯一。
-- 对话模型要有一个默认，向量模型也要有一个默认，两者并存。
-- 所以没法用数据库唯一索引约束，只能在 Service 层用事务保证：
--   先 update ai_model set is_default=0 where model_type=?  再置新的那条为 1。

-- ---------------------------------------------------------------------------
-- 2. 提示词模板表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `ai_prompt_template`;
CREATE TABLE `ai_prompt_template` (
    `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '模板ID',
    `template_name` VARCHAR(100) NOT NULL                COMMENT '模板名称',
    `scene`         VARCHAR(50)  NOT NULL                COMMENT '使用场景：rag（带上下文问答）/ chat（纯聊天）/ fc（工具调用）',
    `content`       TEXT         NOT NULL                COMMENT '模板内容，用 {context} {question} 占位',
    `variables`     VARCHAR(500)          DEFAULT NULL   COMMENT '占位符说明，如 context,question',
    `is_default`    TINYINT      NOT NULL DEFAULT 0      COMMENT '是否该场景默认模板：0否 1是',
    `status`        TINYINT      NOT NULL DEFAULT 0      COMMENT '状态：0启用 1停用',
    `remark`        VARCHAR(500)          DEFAULT NULL   COMMENT '备注',
    `deleted`       TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`     BIGINT                DEFAULT NULL   COMMENT '创建人ID',
    `create_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`     BIGINT                DEFAULT NULL   COMMENT '更新人ID',
    `update_time`   DATETIME              DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_scene` (`scene`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '提示词模板表';

-- 【课堂强调】把提示词放数据库而不是写死在代码里，
-- 才有可能做"不重启服务就调整回答风格"。阶段 4 的医疗免责声明、
-- 引用编号规则都从这里读——这也是答辩时很好讲的一个设计点。

-- ---------------------------------------------------------------------------
-- 3. 会话表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `chat_session`;
CREATE TABLE `chat_session` (
    `id`                BIGINT      NOT NULL AUTO_INCREMENT COMMENT '会话主键',
    `session_id`        VARCHAR(64) NOT NULL                COMMENT '会话业务ID（UUID，给前端的那个，防止用自增ID遍历别人会话）',
    `user_id`           BIGINT      NOT NULL                COMMENT '所属用户ID',
    `title`             VARCHAR(200)         DEFAULT '新会话' COMMENT '会话标题（取首条提问前 20 字）',
    `model_id`          BIGINT               DEFAULT NULL   COMMENT '使用的模型ID（逻辑关联 ai_model.id）',
    `message_count`     INT         NOT NULL DEFAULT 0      COMMENT '消息条数（冗余字段，列表页省一次 count）',
    `last_message_time` DATETIME             DEFAULT NULL   COMMENT '最后一条消息时间（列表按它倒序）',
    `deleted`           TINYINT     NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`         BIGINT               DEFAULT NULL   COMMENT '创建人ID',
    `create_time`       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`         BIGINT               DEFAULT NULL   COMMENT '更新人ID',
    `update_time`       DATETIME             DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_session_id` (`session_id`),
    KEY `idx_user_time` (`user_id`, `last_message_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '会话表';

-- 【课堂强调】主键 id 是给数据库用的，session_id 是给外部用的。
-- 如果让前端直接用自增 id 请求 /chat/history/{id}，改个数字就能看别人的对话——
-- 这叫"越权访问"，是毕设答辩最容易被问倒的安全问题。用不可猜的 UUID 直接堵掉。

-- ---------------------------------------------------------------------------
-- 4. 消息表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `chat_message`;
CREATE TABLE `chat_message` (
    `id`               BIGINT      NOT NULL AUTO_INCREMENT COMMENT '消息ID',
    `session_id`       VARCHAR(64) NOT NULL                COMMENT '所属会话业务ID',
    `user_id`          BIGINT      NOT NULL                COMMENT '所属用户ID（冗余，用于免 join 的权限校验）',
    `msg_role`         VARCHAR(16) NOT NULL                COMMENT '角色：user / assistant / system（role 是 MySQL 8 保留字，故加前缀）',
    `content`          LONGTEXT             DEFAULT NULL   COMMENT '消息正文（assistant 的 Markdown 原文）',
    `model_code`       VARCHAR(100)         DEFAULT NULL   COMMENT '生成该条消息的模型，如 qwen-plus',
    `prompt_tokens`    INT                  DEFAULT NULL   COMMENT '输入 token 数',
    `completion_tokens` INT                 DEFAULT NULL   COMMENT '输出 token 数',
    `total_tokens`     INT                  DEFAULT NULL   COMMENT '合计 token（用于计费和统计大屏）',
    `retrieved_chunks` JSON                 DEFAULT NULL   COMMENT '命中的知识块ID数组，如 [101,205,309]——引用溯源全靠它',
    `cost_time`        BIGINT               DEFAULT NULL   COMMENT '本次生成耗时（毫秒）',
    `msg_status`       TINYINT     NOT NULL DEFAULT 0      COMMENT '状态：0成功 1失败 2生成中断',
    `intent`           VARCHAR(20)          DEFAULT NULL   COMMENT '意图：kb_qa/chitchat/oos/clarify',
    `rewritten_query`  VARCHAR(500)         DEFAULT NULL   COMMENT '改写后用于检索的问题（未改写为 NULL）',
    `audit_status`     TINYINT     NOT NULL DEFAULT 0      COMMENT '审核：0未审 1通过 2部分(有超出) 3未通过(已放行带标记)',
    `audit_reason`     VARCHAR(500)         DEFAULT NULL   COMMENT '审核意见：未通过的原因 / partially 的说明',
    `create_time`      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_session_time` (`session_id`, `create_time`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_intent_time` (`intent`, `create_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '消息表';

-- 【课堂强调】retrieved_chunks 用 JSON 存命中块 ID，是整个引用溯源功能的地基：
-- 前端点"引用卡片"→ 拿块ID → 调 /kb/chunk/{id} 拿原文 → 高亮展示。
-- 为什么不在消息表里存 chunk 全文？因为正文会重复膨胀（一条回答命中 5 块，
-- 每块 500 字就是 2500 字冗余），而块ID只有几个字节。

-- ---------------------------------------------------------------------------
-- 5. 消息反馈表（点赞点踩，也是"评测集"的来源）
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `chat_feedback`;
CREATE TABLE `chat_feedback` (
    `id`          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '反馈ID',
    `message_id`  BIGINT      NOT NULL                COMMENT '被反馈的消息ID',
    `session_id`  VARCHAR(64) NOT NULL                COMMENT '会话业务ID（冗余，便于按会话统计）',
    `user_id`     BIGINT      NOT NULL                COMMENT '反馈人ID',
    `rating`      TINYINT     NOT NULL                COMMENT '评价：1赞 2踩',
    `reason`      VARCHAR(500)         DEFAULT NULL   COMMENT '踩的原因（可选项：答非所问/引用错误/内容不全）',
    `create_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_msg_user` (`message_id`, `user_id`),
    KEY `idx_rating_time` (`rating`, `create_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '消息反馈表';

-- 【课堂强调】uk_msg_user 让"一人一条反馈"，用户改主意就 update 而不是插新记录。
-- 而 idx_rating_time 是为统计大屏的"差评趋势"服务的：踩的比例涨了，说明
-- 要么语料有问题，要么检索召回掉了——这是论文实验章节最好的数据来源。

-- ---------------------------------------------------------------------------
-- 6. MCP 工具注册表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `mcp_tool`;
CREATE TABLE `mcp_tool` (
    `id`           BIGINT      NOT NULL AUTO_INCREMENT COMMENT '工具ID',
    `server_name`  VARCHAR(100) NOT NULL               COMMENT '所属 MCP Server 名称，如 rag-mcp-server',
    `tool_name`    VARCHAR(100) NOT NULL               COMMENT '工具名，如 search_knowledge',
    `tool_desc`    VARCHAR(500) NOT NULL               COMMENT '工具描述（模型靠这段描述决定是否调用，必须写清楚）',
    `input_schema` JSON                 DEFAULT NULL   COMMENT '入参 JSON Schema（tools/list 返回的内容）',
    `enabled`      TINYINT     NOT NULL DEFAULT 1      COMMENT '是否启用：0否 1是',
    `deleted`      TINYINT     NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`    BIGINT               DEFAULT NULL   COMMENT '创建人ID',
    `create_time`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`    BIGINT               DEFAULT NULL   COMMENT '更新人ID',
    `update_time`  DATETIME             DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_server_tool` (`server_name`, `tool_name`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'MCP工具注册表';

-- 【课堂强调】tool_desc 不是写给人看的注释，是写给模型看的"说明书"。
-- 描述写"查询知识库"，模型不知道什么时候该用；写"当用户询问已上传文档中的
-- 具体内容时调用，输入为自然语言问题，返回最相关的 5 个片段"，
-- 调用准确率立刻不一样。阶段 7 会专门做对比实验。

-- ---------------------------------------------------------------------------
-- 7. MCP 调用日志
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `mcp_call_log`;
CREATE TABLE `mcp_call_log` (
    `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '日志ID',
    `server_name`     VARCHAR(100)          DEFAULT NULL   COMMENT 'MCP Server 名称',
    `tool_name`       VARCHAR(100) NOT NULL                COMMENT '被调用的工具名',
    `caller`          VARCHAR(50)           DEFAULT NULL   COMMENT '调用方：ai-service / claude-desktop / cherry-studio',
    `request_param`   TEXT                  DEFAULT NULL   COMMENT '入参 JSON',
    `response_result` TEXT                  DEFAULT NULL   COMMENT '返回结果（需截断，可能很长）',
    `call_status`     TINYINT      NOT NULL DEFAULT 0      COMMENT '结果：0成功 1失败',
    `error_msg`       TEXT                  DEFAULT NULL   COMMENT '异常信息',
    `cost_time`       BIGINT       NOT NULL DEFAULT 0      COMMENT '耗时（毫秒）',
    `call_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '调用时间',
    PRIMARY KEY (`id`),
    KEY `idx_tool_time` (`tool_name`, `call_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'MCP调用日志表';

-- ---------------------------------------------------------------------------
-- 8. 模型调用明细（75 号新增）
--    一次模型调用一行，trace_id 串起一次提问下的全部调用；
--    流水账，只增不改不删，故无 deleted / update_time
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `ai_call_log` (
    `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `trace_id`          VARCHAR(64)  NOT NULL                COMMENT '链路ID：一次提问下的所有调用共用',
    `session_id`        VARCHAR(64)           DEFAULT NULL   COMMENT '会话ID（后台任务为空）',
    `user_id`           BIGINT                DEFAULT NULL   COMMENT '用户ID（系统任务为空）',
    `scene`             VARCHAR(32)  NOT NULL                COMMENT '场景：chat / embedding / rewrite / audit / rerank',
    `model_code`        VARCHAR(64)           DEFAULT NULL   COMMENT '实际调用的模型',
    `prompt_tokens`     INT          NOT NULL DEFAULT 0      COMMENT '输入token（embedding 为估算值）',
    `completion_tokens` INT          NOT NULL DEFAULT 0      COMMENT '输出token',
    `total_tokens`      INT          NOT NULL DEFAULT 0      COMMENT '合计token',
    `cost_time`         BIGINT       NOT NULL DEFAULT 0      COMMENT '耗时（毫秒）',
    `call_status`       TINYINT      NOT NULL DEFAULT 0      COMMENT '结果：0成功 1失败',
    `error_msg`         VARCHAR(500)          DEFAULT NULL   COMMENT '失败原因（截断到500）',
    `create_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '落库时间',
    PRIMARY KEY (`id`),
    KEY `idx_trace_id` (`trace_id`),
    KEY `idx_scene_time` (`scene`, `create_time`),
    KEY `idx_user_time` (`user_id`, `create_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '模型调用明细表';

-- ---------------------------------------------------------------------------
-- 9. 场景 → 模型映射（77 号新增）
--    一个场景可绑多个模型，sort 组成降级链；主键必须是复合键，
--    只按 scene 唯一的话一个场景就只能绑一个模型，降级无从谈起
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `ai_model_scene` (
    `scene`       VARCHAR(32) NOT NULL                COMMENT '场景：chat/rewrite/audit/embedding/rerank',
    `model_id`    BIGINT      NOT NULL                COMMENT 'ai_model.id',
    `sort`        INT         NOT NULL DEFAULT 0      COMMENT '同场景内优先顺序，小的先上（降级链靠它）',
    `update_time` DATETIME             DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`scene`, `model_id`),
    KEY `idx_scene_sort` (`scene`, `sort`),
    KEY `idx_model` (`model_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '场景→模型映射：一个场景可配多个，按 sort 组成降级链';

-- 种子：主用 + 备用。前提是上面的 ai_model 种子已插入（id 1~6）。
INSERT IGNORE INTO `ai_model_scene` (`scene`, `model_id`, `sort`)
VALUES ('chat', 1, 1),
       ('chat', 2, 2),
       ('rewrite', 1, 1),
       ('audit', 2, 1),
       ('embedding', 4, 1),
       ('rerank', 6, 1);
-- ============================================================================
--  50_seed_auth.sql —— rag_auth 种子数据
--
--  两个演示账号（密码都是 123456）：
--    naruto / 123456  → 超级管理员（ADMIN），能看后台全部菜单
--    sasuke / 123456  → 普通用户（USER），只能看到前台 AI 助手
--
--  用户ID 故意从 1001 开始：阶段 1 的 LoginController 里签发 Token 用的就是
--  1001L，接上数据库后不用改任何演示数据，学生不会觉得"对不上"。
--
--  密码哈希：$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG
--  已验证匹配明文 123456。BCrypt 是加盐哈希，同一个密码每次生成的结果都不同，
--  所以不要试图"看懂"这个字符串，只能靠 matches() 校验。
-- ============================================================================

USE `rag_auth`;

-- ---------------------------------------------------------------------------
-- 部门：一棵只有两层的树，够讲 ancestors 的用法
-- ---------------------------------------------------------------------------
INSERT INTO `sys_dept` (`id`, `parent_id`, `ancestors`, `dept_name`, `sort`, `leader`, `status`, `create_by`, `create_time`)
VALUES (100, 0, '0', '木叶村', 0, '纲手', 0, 1, NOW()),
       (101, 100, '0,100', '第七班', 1, '卡卡西', 0, 1, NOW()),
       (102, 100, '0,100', '情报部', 2, '鹿丸', 0, 1, NOW());

-- ---------------------------------------------------------------------------
-- 角色
-- ---------------------------------------------------------------------------
INSERT INTO `sys_role` (`id`, `role_name`, `role_key`, `data_scope`, `sort`, `status`, `remark`, `create_by`, `create_time`)
VALUES (1, '超级管理员', 'ADMIN', 1, 0, 0, '拥有全部权限，可管理用户与模型', 1, NOW()),
       (2, '普通用户', 'USER', 3, 1, 0, '只能使用 AI 助手与查看公告，数据范围仅本人', 1, NOW());

-- ---------------------------------------------------------------------------
-- 用户（密码均为 123456）
--   1001~1003 为后台管理用户（user_type=1）：有部门、有角色，登录后进后台
--   2001~2003 为前台注册用户（user_type=2）：无部门、只挂 USER 角色，登录后只能进 AI 助手
--   两类用户共用同一张表、同一个登录接口，靠 user_type 隔离——分表的代价见 README
-- ---------------------------------------------------------------------------
INSERT INTO `sys_user` (`id`, `username`, `user_type`, `password`, `nickname`, `email`, `phone`, `gender`, `dept_id`,
                        `status`, `pwd_update_time`, `remark`, `create_by`, `create_time`)
VALUES (1001, 'naruto', 1,
        '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
        '漩涡鸣人', 'naruto@konoha.com', '13800000001', 1, 101,
        0, NOW(), '演示用管理员账号', 1, NOW()),
       (1002, 'sasuke', 1,
        '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
        '宇智波佐助', 'sasuke@konoha.com', '13800000002', 1, 101,
        0, NOW(), '演示用普通账号', 1, NOW()),
       (1003, 'sakura', 1,
        '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
        '春野樱', 'sakura@konoha.com', '13800000003', 2, 102,
        0, NOW(), '演示用已禁用账号（status=1，登录应被拒）', 1, NOW()),
       (2001, 'hinata', 2,
        '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
        '日向雏田', 'hinata@konoha.com', '13900000001', 2, NULL,
        0, NOW(), '前台注册用户示例', NULL, NOW()),
       (2002, 'shikamaru', 2,
        '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
        '奈良鹿丸', 'shikamaru@konoha.com', '13900000002', 1, NULL,
        0, NOW(), '前台注册用户示例', NULL, NOW()),
       (2003, 'ino', 2,
        '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
        '山中井野', 'ino@konoha.com', '13900000003', 2, NULL,
        0, NOW(), '前台注册用户示例', NULL, NOW());

UPDATE `sys_user` SET `status` = 1 WHERE `id` = 1003;

-- ---------------------------------------------------------------------------
-- 用户-角色
--   前台用户注册时由后端自动绑 USER(2)，不需要管理员手工分配
-- ---------------------------------------------------------------------------
INSERT INTO `sys_user_role` (`user_id`, `role_id`)
VALUES (1001, 1),
       (1002, 2),
       (1003, 2),
       (2001, 2),
       (2002, 2),
       (2003, 2);

-- ---------------------------------------------------------------------------
-- 菜单与权限点
--   M = 目录  C = 菜单  F = 按钮
--   path 与前端 router/index.js 的真实路由保持一致
-- ---------------------------------------------------------------------------
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES
-- 前台
(1000, 0,    '前台服务',   'M', '/',                 NULL,                 'ChatDotRound', 0, 0, 0, 1, NOW()),
(1001, 1000, 'AI 助手',    'C', '/chat',             'ai:chat',            'ChatLineRound', 0, 0, 0, 1, NOW()),

-- 后台目录
(2000, 0,    '后台管理',   'M', '/admin',            NULL,                 'Setting',      1, 0, 0, 1, NOW()),

-- 统计大屏
(2001, 2000, '统计大屏',   'C', '/admin/dashboard',  'sys:dashboard',      'DataLine',     1, 0, 0, 1, NOW()),

-- 大模型管理
(2002, 2000, '大模型管理', 'C', '/admin/model',      'ai:model:list',      'Cpu',          2, 0, 0, 1, NOW()),
(200201, 2002, '模型新增', 'F', NULL,                'ai:model:add',       NULL,           1, 1, 0, 1, NOW()),
(200202, 2002, '模型修改', 'F', NULL,                'ai:model:edit',      NULL,           2, 1, 0, 1, NOW()),
(200203, 2002, '模型删除', 'F', NULL,                'ai:model:remove',    NULL,           3, 1, 0, 1, NOW()),
(200204, 2002, '对话测试', 'F', NULL,                'ai:model:test',      NULL,           4, 1, 0, 1, NOW()),

-- 知识库管理
(2003, 2000, '知识库管理', 'C', '/admin/kb',         'kb:doc:list',        'Collection',   3, 0, 0, 1, NOW()),
(200301, 2003, '文档上传', 'F', NULL,                'kb:doc:upload',      NULL,           1, 1, 0, 1, NOW()),
(200302, 2003, '文档删除', 'F', NULL,                'kb:doc:remove',      NULL,           2, 1, 0, 1, NOW()),
(200303, 2003, '重建索引', 'F', NULL,                'kb:doc:reindex',     NULL,           3, 1, 0, 1, NOW()),

-- 采集管理
(2004, 2000, '采集管理',   'C', '/admin/crawl',      'crawl:task:list',    'Download',     4, 0, 0, 1, NOW()),
(200401, 2004, '任务新增', 'F', NULL,                'crawl:task:add',     NULL,           1, 1, 0, 1, NOW()),
(200402, 2004, '立即执行', 'F', NULL,                'crawl:task:run',     NULL,           2, 1, 0, 1, NOW()),

-- 用户管理
(2005, 2000, '用户管理',   'C', '/admin/user',       'sys:user:list',      'User',         5, 0, 0, 1, NOW()),
(200501, 2005, '用户新增', 'F', NULL,                'sys:user:add',       NULL,           1, 1, 0, 1, NOW()),
(200502, 2005, '用户修改', 'F', NULL,                'sys:user:edit',      NULL,           2, 1, 0, 1, NOW()),
(200503, 2005, '用户删除', 'F', NULL,                'sys:user:remove',    NULL,           3, 1, 0, 1, NOW()),
(200504, 2005, '重置密码', 'F', NULL,                'sys:user:resetPwd',  NULL,           4, 1, 0, 1, NOW()),
(200505, 2005, '分配角色', 'F', NULL,                'sys:user:assignRole', NULL,          5, 1, 0, 1, NOW()),

-- 公告管理
(2006, 2000, '公告管理',   'C', '/admin/notice',     'sys:notice:list',    'Bell',         6, 0, 0, 1, NOW()),
(200601, 2006, '公告新增', 'F', NULL,                'sys:notice:add',     NULL,           1, 1, 0, 1, NOW()),
(200602, 2006, '公告修改', 'F', NULL,                'sys:notice:edit',    NULL,           2, 1, 0, 1, NOW()),
(200603, 2006, '公告删除', 'F', NULL,                'sys:notice:remove',  NULL,           3, 1, 0, 1, NOW()),
(200604, 2006, '公告发布', 'F', NULL,                'sys:notice:publish', NULL,           4, 1, 0, 1, NOW()),

-- 角色管理（独立页面，C 类菜单；原先挂在系统管理下的 F 权限点已升级为页面）
(2008, 2000, '角色管理',   'C', '/admin/role',       'sys:role:list',      'UserFilled',   8, 0, 0, 1, NOW()),
(200801, 2008, '角色新增', 'F', NULL,                'sys:role:add',       NULL,           1, 1, 0, 1, NOW()),
(200802, 2008, '角色修改', 'F', NULL,                'sys:role:edit',      NULL,           2, 1, 0, 1, NOW()),
(200803, 2008, '角色删除', 'F', NULL,                'sys:role:remove',    NULL,           3, 1, 0, 1, NOW()),
(200804, 2008, '分配菜单', 'F', NULL,                'sys:role:assignMenu', NULL,          4, 1, 0, 1, NOW()),

-- 系统管理（占位页，子项暂时都是 F 权限点，阶段 9 逐个落页面）
(2007, 2000, '系统管理',   'C', '/admin/system',     'sys:manage',         'Tools',        7, 0, 0, 1, NOW()),
(200704, 2007, '操作日志', 'F', NULL,                'sys:log:list',       NULL,           4, 1, 0, 1, NOW()),

-- 菜单管理（独立页面；原先挂在系统管理下的 F 权限点 200702 已升级为 C 菜单 2009）
(2009, 2000, '菜单管理',   'C', '/admin/menu',       'sys:menu:list',      'Menu',         9, 0, 0, 1, NOW()),
(200901, 2009, '菜单新增', 'F', NULL,                'sys:menu:add',       NULL,           1, 1, 0, 1, NOW()),
(200902, 2009, '菜单修改', 'F', NULL,                'sys:menu:edit',      NULL,           2, 1, 0, 1, NOW()),
(200903, 2009, '菜单删除', 'F', NULL,                'sys:menu:remove',    NULL,           3, 1, 0, 1, NOW());

-- ---------------------------------------------------------------------------
-- 角色-菜单：ADMIN 全给，USER 只给前台
-- ---------------------------------------------------------------------------
-- ADMIN：全部菜单（用 select 自动展开，避免手写漏项）
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, `id` FROM `sys_menu` WHERE `deleted` = 0;

-- USER：只有"前台服务"和"AI 助手"
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
VALUES (2, 1000),
       (2, 1001);

-- 【课堂强调】给 ADMIN 授全部权限用 select 而不是手写 30 行 insert，
-- 这不是偷懒——手写的清单在新增菜单后必然漏授权，然后就会出现
-- "管理员点不进自己刚加的页面"这种很难查的问题。

-- ============================================================================
--  验证
--    select u.username, r.role_name from sys_user u
--      join sys_user_role ur on ur.user_id = u.id
--      join sys_role r on r.id = ur.role_id;
--  应看到 naruto→超级管理员、sasuke→普通用户、sakura→普通用户
--
--    select count(*) from sys_role_menu where role_id = 1;   -- 应为菜单总数
--    select count(*) from sys_role_menu where role_id = 2;   -- 应为 2
-- ============================================================================
-- ============================================================================
--  51_seed_ai.sql —— rag_ai 种子数据
--  前置：先执行 30_ai_schema.sql
--  （原 51_seed_biz_ai.sql：rag_biz 库已随 rag-biz 模块一起移除，biz 段删除）
-- ============================================================================

USE `rag_ai`;

-- 模型配置：api_key 一律留空，由后台"大模型管理"页面录入（AES 加密后写库）。
-- 千万不要把真 Key 写进 SQL——这个文件是要进 Git 的。
INSERT INTO `ai_model` (`id`, `model_name`, `model_code`, `provider`, `model_type`, `base_url`, `api_key`,
                        `dimension`, `temperature`, `top_p`, `max_tokens`, `is_default`, `status`, `sort`, `remark`,
                        `create_by`, `create_time`)
VALUES (1, '通义千问-Plus', 'qwen-plus', 'dashscope', 1,
        'https://dashscope.aliyuncs.com/compatible-mode', NULL, NULL, 0.70, 0.80, 2048, 1, 0, 1,
        '默认对话模型，性价比高，教学首选', 1, NOW()),
       (2, '通义千问-Max', 'qwen-max', 'dashscope', 1,
        'https://dashscope.aliyuncs.com/compatible-mode', NULL, NULL, 0.50, 0.80, 4096, 0, 0, 2,
        '效果更好但更贵，用于对比实验', 1, NOW()),
       (3, '本地 Qwen3-8B', 'qwen3:8b', 'ollama', 1,
        'http://localhost:11434', NULL, NULL, 0.70, 0.90, 2048, 0, 1, 3,
        'Ollama 本地兜底，断网也能演示（默认停用）', 1, NOW()),
       (4, '通义向量 v4', 'text-embedding-v4', 'dashscope', 2,
        'https://dashscope.aliyuncs.com/compatible-mode', NULL, 1024, NULL, NULL, NULL, 1, 0, 1,
        '默认 Embedding，维度 1024，与 kb_knowledge.dimension 必须一致', 1, NOW()),
       (5, '本地 bge-m3', 'bge-m3', 'ollama', 2,
        'http://localhost:11434', NULL, 1024, NULL, NULL, NULL, 0, 1, 2,
        '本地向量模型，注意：与 DashScope 同时存在会引发注入歧义，需 @Qualifier', 1, NOW()),
       (6, 'gte-rerank', 'gte-rerank', 'dashscope', 3,
        'https://dashscope.aliyuncs.com/compatible-mode', NULL, NULL, NULL, NULL, NULL, 0, 1, 1,
        '重排序模型，阶段 4 检索优化时启用', 1, NOW());

-- 提示词模板：RAG 场景的默认模板，把"引用编号规则"和"不越界"写进提示词
INSERT INTO `ai_prompt_template` (`id`, `template_name`, `scene`, `content`, `variables`, `is_default`, `status`,
                                  `remark`, `create_by`, `create_time`)
VALUES (1, 'RAG 问答-默认', 'rag',
        '你是一个严谨的知识库助手。请严格依据下面提供的【参考资料】回答问题。\n\n要求：\n1. 只使用参考资料中的信息，不得编造；资料中没有的内容，直接回答"根据现有资料无法确定"。\n2. 引用资料时，在句末用 [1] [2] 标注来源编号，编号与资料序号对应。\n3. 回答使用简体中文，条理清晰，必要时用列表。\n\n【参考资料】\n{context}\n\n【用户问题】\n{question}',
        'context,question', 1, 0, '阶段 4 的核心，改这里就能调整回答风格，不用改代码', 1, NOW()),
       (2, '纯聊天-默认', 'chat',
        '你是 RAG 智能知识库助手，回答简洁准确。不确定的内容要明确说明不确定。',
        NULL, 1, 0, '不带知识库的普通对话', 1, NOW()),
       (3, '工具调用-默认', 'fc',
        '你可以调用工具获取实时数据。需要用户信息、公告、统计类数据时优先调用工具，不要凭记忆回答。',
        NULL, 1, 0, '阶段 6 Function Calling 使用', 1, NOW());

-- MCP 工具注册：先放三条，阶段 7 由 rag-mcp-server 启动时自动注册/覆盖
INSERT INTO `mcp_tool` (`server_name`, `tool_name`, `tool_desc`, `input_schema`, `enabled`, `create_by`, `create_time`)
VALUES ('rag-mcp-server', 'search_knowledge',
        '当用户询问已上传文档中的具体内容、条款、数据时调用。输入为自然语言问题，返回最相关的知识片段及来源。',
        '{"type":"object","properties":{"query":{"type":"string","description":"检索问题"},"kbCode":{"type":"string","description":"知识库编码，可选"},"topK":{"type":"integer","description":"返回条数，默认5"}},"required":["query"]}',
        1, 1, NOW()),
       ('rag-mcp-server', 'get_notice',
        '当用户询问系统公告、通知、维护安排时调用，返回最新已发布公告列表。',
        '{"type":"object","properties":{"limit":{"type":"integer","description":"返回条数，默认5"}},"required":[]}',
        1, 1, NOW()),
       ('rag-mcp-server', 'list_model',
        '当用户询问系统支持哪些大模型、当前默认模型是什么时调用。',
        '{"type":"object","properties":{},"required":[]}',
        1, 1, NOW());
-- ============================================================================
-- 60_add_role_menu.sql —— 增量：角色管理升级为独立页面
-- 适用：已执行过 50_seed_auth.sql 的存量库（rag_auth）
-- 全新环境不用跑本脚本：50 号脚本已包含同样内容
--
-- 变更点：
--   1. 删除旧权限点 200701（"角色管理"F 按钮，挂在系统管理下）
--   2. 新增 C 类菜单 2008（/admin/role）+ 4 个按钮权限点
--   3. 给 ADMIN 授权全部新菜单
--   注意：menu 表有 UNIQUE 主键，用 INSERT ... SELECT ... WHERE NOT EXISTS 幂等化，
--         重复执行不会报错（脚本可重入是增量脚本的基本要求）
-- ============================================================================

USE `rag_auth`;

-- 1. 清理旧权限点及其授权关联
DELETE FROM `sys_role_menu` WHERE `menu_id` = 200701;
DELETE FROM `sys_menu`      WHERE `id`      = 200701;

-- 2. 新增角色管理页面菜单（M目录 2000 下，排在系统管理之后）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 2008, 2000, '角色管理', 'C', '/admin/role', 'sys:role:list', 'UserFilled', 8, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 2008);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200801, 2008, '角色新增', 'F', NULL, 'sys:role:add',        NULL, 1, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200801);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200802, 2008, '角色修改', 'F', NULL, 'sys:role:edit',       NULL, 2, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200802);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200803, 2008, '角色删除', 'F', NULL, 'sys:role:remove',     NULL, 3, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200803);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200804, 2008, '分配菜单', 'F', NULL, 'sys:role:assignMenu', NULL, 4, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200804);

-- 3. ADMIN 角色补授权（只补缺的，不重复插）
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, m.`id` FROM `sys_menu` m
WHERE m.`id` IN (2008, 200801, 200802, 200803, 200804)
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = 1 AND rm.`menu_id` = m.`id`);

-- ============================================================================
--  验证
--    SELECT id, menu_name, menu_type, perms FROM sys_menu WHERE id >= 2008;
--    -- 应有 5 行：2008(C) + 4 个 F
--    SELECT count(*) FROM sys_role_menu WHERE role_id = 1 AND menu_id >= 2008;
--    -- 应为 5
-- ============================================================================
-- ============================================================================
-- 61_add_menu_manage.sql —— 增量：菜单管理升级为独立页面
-- 适用：已执行过 50_seed_auth.sql + 60_add_role_menu.sql 的存量库（rag_auth）
-- 全新环境不用跑本脚本：50 号脚本已包含同样内容
--
-- 变更点：
--   1. 删除旧权限点 200702（"菜单管理"F 按钮，挂在系统管理 2007 下）
--   2. 新增 C 类菜单 2009（/admin/menu）+ 3 个按钮权限点
--   3. 给 ADMIN 授权全部新菜单
--
-- 幂等：INSERT ... WHERE NOT EXISTS 保证可重复执行；DELETE 幂等天然成立。
-- ============================================================================

USE `rag_auth`;

-- 1. 清理旧权限点及其授权关联
--    注意顺序：先删关联再删菜单，否则关联表会留下指向已删菜单的孤儿记录
DELETE FROM `sys_role_menu` WHERE `menu_id` = 200702;
DELETE FROM `sys_menu`      WHERE `id`      = 200702;

-- 2. 菜单管理页面（M目录 2000 下，排在角色管理之后）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 2009, 2000, '菜单管理', 'C', '/admin/menu', 'sys:menu:list', 'Menu', 9, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 2009);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200901, 2009, '菜单新增', 'F', NULL, 'sys:menu:add',    NULL, 1, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200901);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200902, 2009, '菜单修改', 'F', NULL, 'sys:menu:edit',   NULL, 2, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200902);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200903, 2009, '菜单删除', 'F', NULL, 'sys:menu:remove', NULL, 3, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200903);

-- 3. ADMIN 角色补授权（只补缺的，不重复插）
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, m.`id` FROM `sys_menu` m
WHERE m.`id` IN (2009, 200901, 200902, 200903)
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = 1 AND rm.`menu_id` = m.`id`);

-- ============================================================================
--  验证
--    SELECT id, parent_id, menu_name, menu_type, path, perms FROM sys_menu WHERE id >= 2009;
--    -- 应有 4 行：2009(C) + 3 个 F
--    SELECT count(*) FROM sys_menu WHERE id = 200702;              -- 应为 0
--    SELECT count(*) FROM sys_role_menu WHERE role_id = 1 AND menu_id >= 2009;  -- 应为 4
-- ============================================================================
-- ============================================================================
--  71_add_user_type.sql —— sys_user 增加「用户类型」，区分后台管理用户与前台注册用户
--
--  适用环境：已经用旧版 10 号脚本建过库的环境（全新环境直接跑 10 号即可，不用跑本脚本）
--  幂等性：可重复执行。列/索引是否存在用 information_schema 判断，
--          数据插入用 NOT EXISTS 防重，跑两遍不会报错也不会插重复数据。
--
--  执行方式（注意中文编码，不要用 PowerShell 管道重定向）：
--    docker cp sql/71_add_user_type.sql rag-mysql:/tmp/71.sql
--    docker exec rag-mysql sh -c "mysql -uroot -p123456 --default-character-set=utf8mb4 rag_auth < /tmp/71.sql"
--
--  为什么用「单表 + 类型字段」而不是拆两张表：
--    两类用户的认证链路完全一致（账号密码 + BCrypt + 失败锁定 + JWT），
--    差异只在「归属」（后台用户挂部门）和「权限」（靠角色解决，已有 RBAC）。
--    拆表的代价是所有以 user_id 为外键的表（会话、收藏、报工记录……）
--    都要变成「两列外键 + 一列类型」，任何按用户查询的地方都得先判断类型。
-- ============================================================================

USE `rag_auth`;

-- ---------------------------------------------------------------------------
-- ① 加列：已存在则跳过
--    MySQL 8.0 没有 ADD COLUMN IF NOT EXISTS（那是 MariaDB 的语法），
--    只能用 information_schema 查一下再拼动态 SQL。
-- ---------------------------------------------------------------------------
SET @ddl := (SELECT IF(
        (SELECT COUNT(*)
         FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = 'rag_auth'
           AND TABLE_NAME = 'sys_user'
           AND COLUMN_NAME = 'user_type') = 0,
        'ALTER TABLE `sys_user` ADD COLUMN `user_type` TINYINT NOT NULL DEFAULT 1 COMMENT ''用户类型：1后台管理用户 2前台注册用户'' AFTER `username`',
        'DO 0'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------------
-- ② 加索引：列表页固定带 user_type 过滤，没有索引会全表扫
-- ---------------------------------------------------------------------------
SET @ddl := (SELECT IF(
        (SELECT COUNT(*)
         FROM information_schema.STATISTICS
         WHERE TABLE_SCHEMA = 'rag_auth'
           AND TABLE_NAME = 'sys_user'
           AND INDEX_NAME = 'idx_user_type') = 0,
        'ALTER TABLE `sys_user` ADD KEY `idx_user_type` (`user_type`)',
        'DO 0'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------------
-- ③ 存量数据：老库里所有账号都是后台账号，默认值 1 已经对了，这里不做改动。
--    如果把前台注册用户误标成了 1，用这条核对：
--      SELECT id, username, user_type FROM sys_user ORDER BY user_type, id;
-- ---------------------------------------------------------------------------

-- ---------------------------------------------------------------------------
-- ④ 补 3 条前台用户种子（密码 123456，与后台账号同一个 BCrypt 密文）
--    IF NOT EXISTS 的等价写法：INSERT ... SELECT ... WHERE NOT EXISTS
-- ---------------------------------------------------------------------------
INSERT INTO `sys_user` (`id`, `username`, `user_type`, `password`, `nickname`, `email`, `phone`,
                        `gender`, `dept_id`, `status`, `pwd_update_time`, `remark`, `create_by`, `create_time`)
SELECT 2001, 'hinata', 2,
       '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
       '日向雏田', 'hinata@konoha.com', '13900000001', 2, NULL, 0, NOW(), '前台注册用户示例', NULL, NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `sys_user` WHERE `id` = 2001)
  AND NOT EXISTS (SELECT 1 FROM `sys_user` WHERE `username` = 'hinata');

INSERT INTO `sys_user` (`id`, `username`, `user_type`, `password`, `nickname`, `email`, `phone`,
                        `gender`, `dept_id`, `status`, `pwd_update_time`, `remark`, `create_by`, `create_time`)
SELECT 2002, 'shikamaru', 2,
       '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
       '奈良鹿丸', 'shikamaru@konoha.com', '13900000002', 1, NULL, 0, NOW(), '前台注册用户示例', NULL, NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `sys_user` WHERE `id` = 2002)
  AND NOT EXISTS (SELECT 1 FROM `sys_user` WHERE `username` = 'shikamaru');

INSERT INTO `sys_user` (`id`, `username`, `user_type`, `password`, `nickname`, `email`, `phone`,
                        `gender`, `dept_id`, `status`, `pwd_update_time`, `remark`, `create_by`, `create_time`)
SELECT 2003, 'ino', 2,
       '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
       '山中井野', 'ino@konoha.com', '13900000003', 2, NULL, 0, NOW(), '前台注册用户示例', NULL, NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `sys_user` WHERE `id` = 2003)
  AND NOT EXISTS (SELECT 1 FROM `sys_user` WHERE `username` = 'ino');

-- ---------------------------------------------------------------------------
-- ⑤ 前台用户绑 USER 角色（role_id = 2）
--    正常流程里注册接口会自己绑，这里只是给种子数据补齐
-- ---------------------------------------------------------------------------
INSERT INTO `sys_user_role` (`user_id`, `role_id`)
SELECT u.id, 2
FROM `sys_user` u
WHERE u.id IN (2001, 2002, 2003)
  AND NOT EXISTS (SELECT 1 FROM `sys_user_role` ur WHERE ur.user_id = u.id AND ur.role_id = 2);

-- ---------------------------------------------------------------------------
-- ⑥ 校验（执行完肉眼看一眼）
-- ---------------------------------------------------------------------------
SELECT `user_type`, COUNT(*) AS cnt
FROM `sys_user`
WHERE `deleted` = 0
GROUP BY `user_type`;

SELECT u.id, u.username, u.user_type, HEX(u.nickname) AS hex_nickname, u.dept_id
FROM `sys_user` u
WHERE u.id IN (1001, 1002, 2001, 2002, 2003)
ORDER BY u.id;
-- ============================================================================
-- 72_add_public_manage.sql —— 增量：公共配置功能（数据字典 + 公告管理）
-- 适用：已执行过 50/60/61/71 的存量库（rag_auth）
--
-- 变更点：
--   1. 新表 sys_dict_type / sys_dict_item（数据字典：类型 + 字典项两级）
--   2. 新表 sys_notice（公告：草稿 / 已发布 / 已下线 三态 + 有效期 + 置顶）
--   3. 「数据字典」挂在「后台管理」(2000) 下，排序 10，路径 /admin/dict
--   4. 「公告管理」(2006) 早已在「后台管理」下，本脚本只补 4 个按钮权限点
--   5. ADMIN 补授权 + 字典种子数据 + 两条演示公告
--
-- 幂等：建表用 CREATE TABLE IF NOT EXISTS，菜单/授权/种子用 WHERE NOT EXISTS。
-- ============================================================================

USE `rag_auth`;

-- ---------------------------------------------------------------------------
-- 1. 字典类型表
-- ---------------------------------------------------------------------------
-- 【为什么字典要拆成两张表】
-- 如果把"男/女""正常/停用"这些选项写死在代码或前端下拉里，
-- 运营想加一个"保密"就要改代码发版。字典表把"可选值"变成数据，
-- 加选项 = 后台点两下，不用发版。这是"配置优于编码"最便宜的落地方式。
--
-- 两级结构：dict_type 是"哪一类枚举"，dict_item 是"这类枚举有哪些取值"。
-- 关联字段用 dict_type（字符串编码）而不是 type_id（物理 ID）：
-- 代码里要写 @DictType("sys_user_gender")，用编码可读、可跨库、可导出；
-- 也正因为如此，dict_type 编码必须全局唯一且创建后不可改。
CREATE TABLE IF NOT EXISTS `sys_dict_type` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '字典类型ID',
    `dict_name`   VARCHAR(100) NOT NULL                COMMENT '字典名称，如 用户性别',
    `dict_type`   VARCHAR(100) NOT NULL                COMMENT '字典编码，如 sys_user_gender（代码里引用这个，创建后不可改）',
    `status`      TINYINT      NOT NULL DEFAULT 0      COMMENT '状态：0正常 1停用（停用后下拉不再返回其字典项）',
    `remark`      VARCHAR(500)          DEFAULT NULL   COMMENT '备注',
    `deleted`     TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`   BIGINT                DEFAULT NULL   COMMENT '创建人ID',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`   BIGINT                DEFAULT NULL   COMMENT '更新人ID',
    `update_time` DATETIME              DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_dict_type` (`dict_type`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '字典类型表';

-- ---------------------------------------------------------------------------
-- 2. 字典项表
-- ---------------------------------------------------------------------------
-- 【item_value 为什么用 VARCHAR 而不是 INT】
-- 枚举值不一定是数字：Y/N、SUCCESS/FAIL、PDF/DOCX 都是字符串。
-- 统一存字符串，由使用方按需转换，字典层不预设业务语义。
--
-- 【唯一索引为什么是 (dict_type, item_value) 复合】
-- "1" 这个值在 sys_user_gender 里是"男"，在 sys_common_status 里是"正常"，
-- 不同字典类型下允许重复；同一类型下重复才是错误（下拉出现两个"男"）。
-- 所以唯一约束只能建在组合上，这也是逻辑外键的典型写法。
CREATE TABLE IF NOT EXISTS `sys_dict_item` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '字典项ID',
    `dict_type`   VARCHAR(100) NOT NULL                COMMENT '所属字典编码（逻辑关联 sys_dict_type.dict_type，不建物理外键）',
    `item_label`  VARCHAR(100) NOT NULL                COMMENT '显示名称，如 男',
    `item_value`  VARCHAR(100) NOT NULL                COMMENT '实际存库的值，如 1',
    `tag_type`    VARCHAR(20)           DEFAULT NULL   COMMENT '前端 el-tag 配色：success/info/warning/danger/primary，NULL=默认',
    `sort`        INT          NOT NULL DEFAULT 0      COMMENT '显示顺序',
    `is_default`  TINYINT      NOT NULL DEFAULT 0      COMMENT '是否默认选中：0否 1是（同一类型下应只有一个）',
    `status`      TINYINT      NOT NULL DEFAULT 0      COMMENT '状态：0正常 1停用',
    `remark`      VARCHAR(500)          DEFAULT NULL   COMMENT '备注',
    `deleted`     TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`   BIGINT                DEFAULT NULL   COMMENT '创建人ID',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`   BIGINT                DEFAULT NULL   COMMENT '更新人ID',
    `update_time` DATETIME              DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_type_value` (`dict_type`, `item_value`),
    KEY `idx_dict_type` (`dict_type`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '字典项表';

-- ---------------------------------------------------------------------------
-- 3. 公告表
-- ---------------------------------------------------------------------------
-- 【status 与 publish_status 的区别，课上必须讲清】
--   status          = 记录本身是否有效（0正常 1停用），全库统一语义；
--   publish_status  = 公告的业务生命周期（0草稿 1已发布 2已下线）。
-- 两个字段语义不同，不能合并。合并的后果：想"撤下"一条已发布公告时，
-- 分不清是"这条公告下架"还是"这条公告记录作废了"。
--
-- 【为什么要有 start_time / end_time】
-- 公告天然有时效：活动公告 10 月 1 日才生效，过期自动不展示。
-- 靠人工到点去点"下线"一定会漏，用时间窗 + 查询条件过滤才是可运维的写法。
CREATE TABLE IF NOT EXISTS `sys_notice` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '公告ID',
    `notice_title`   VARCHAR(100) NOT NULL                COMMENT '公告标题',
    `notice_type`    TINYINT      NOT NULL DEFAULT 1      COMMENT '公告类型：1通知 2公告（取值建议来自字典 sys_notice_type）',
    `notice_content` TEXT                  DEFAULT NULL   COMMENT '公告正文（富文本或纯文本）',
    `publish_status` TINYINT      NOT NULL DEFAULT 0      COMMENT '发布状态：0草稿 1已发布 2已下线',
    `is_top`         TINYINT      NOT NULL DEFAULT 0      COMMENT '是否置顶：0否 1是（前台横幅优先取置顶）',
    `start_time`     DATETIME              DEFAULT NULL   COMMENT '生效时间，NULL=立即生效',
    `end_time`       DATETIME              DEFAULT NULL   COMMENT '失效时间，NULL=永久有效',
    `publish_time`   DATETIME              DEFAULT NULL   COMMENT '首次发布时间',
    `publisher_id`   BIGINT                DEFAULT NULL   COMMENT '发布人ID',
    `view_count`     INT          NOT NULL DEFAULT 0      COMMENT '浏览次数（前台展示一次 +1）',
    `status`         TINYINT      NOT NULL DEFAULT 0      COMMENT '记录状态：0正常 1停用',
    `remark`         VARCHAR(500)          DEFAULT NULL   COMMENT '备注',
    `deleted`        TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`      BIGINT                DEFAULT NULL   COMMENT '创建人ID',
    `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`      BIGINT                DEFAULT NULL   COMMENT '更新人ID',
    `update_time`    DATETIME              DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_publish` (`publish_status`, `is_top`, `publish_time`),
    KEY `idx_time_window` (`start_time`, `end_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '公告表';

-- ---------------------------------------------------------------------------
-- 4. 菜单：数据字典（挂「后台管理」2000 下，排在最后）
-- ---------------------------------------------------------------------------
-- 【清理】昨天试写时留下一条 200703「字典管理」(F, sys:dict:list) 挂在"系统管理"下。
-- 它和本次的 3010「数据字典」权限点重复，且 F 类型不承载页面入口 —— 删掉。
-- 顺序仍是"先删关联、再删菜单"，否则 sys_role_menu 留孤儿记录。
DELETE FROM `sys_role_menu` WHERE `menu_id` = 200703;
DELETE FROM `sys_menu`      WHERE `id` = 200703;

-- 2000~2009 已占用，字典用 3010 段，和现有 ID 不冲突，也不打乱已有编号。
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `remark`, `create_by`, `create_time`)
SELECT 3010, 2000, '数据字典', 'C', '/admin/dict', NULL, 'sys:dict:list', 'Notebook', 10, 0, 0, '字典类型与字典项维护', 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 3010);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 301001, 3010, '字典新增', 'F', NULL, NULL, 'sys:dict:add', NULL, 1, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 301001);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 301002, 3010, '字典修改', 'F', NULL, NULL, 'sys:dict:edit', NULL, 2, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 301002);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 301003, 3010, '字典删除', 'F', NULL, NULL, 'sys:dict:remove', NULL, 3, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 301003);

-- ---------------------------------------------------------------------------
-- 5. 菜单：公告管理（2006 早在 2000 下，路径 /admin/notice，本脚本只补按钮）
-- ---------------------------------------------------------------------------
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200601, 2006, '公告新增', 'F', NULL, NULL, 'sys:notice:add', NULL, 1, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200601);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200602, 2006, '公告修改', 'F', NULL, NULL, 'sys:notice:edit', NULL, 2, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200602);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200603, 2006, '公告删除', 'F', NULL, NULL, 'sys:notice:remove', NULL, 3, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200603);

-- 发布/下线单独一个权限点：内容和上线是两类操作，运营可以只给发布权不给编辑权
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200604, 2006, '公告发布', 'F', NULL, NULL, 'sys:notice:publish', NULL, 4, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200604);

-- 【校正】200601~200603 在昨天的试写中已插入过（200603 当时写成了"公告发布"），
-- 只靠 INSERT + NOT EXISTS 会把它跳过，留下两个 sys:notice:publish。
-- 这里显式纠正一次，脚本才能在任何历史状态的库上收敛到同一结果——
-- 增量脚本的价值就在于"重复执行结果不变"，不是"只跑一次对"。
UPDATE `sys_menu` SET `parent_id` = 2006, `menu_name` = '公告新增', `perms` = 'sys:notice:add',     `sort` = 1 WHERE `id` = 200601;
UPDATE `sys_menu` SET `parent_id` = 2006, `menu_name` = '公告修改', `perms` = 'sys:notice:edit',    `sort` = 2 WHERE `id` = 200602;
UPDATE `sys_menu` SET `parent_id` = 2006, `menu_name` = '公告删除', `perms` = 'sys:notice:remove',  `sort` = 3 WHERE `id` = 200603;
UPDATE `sys_menu` SET `parent_id` = 2006, `menu_name` = '公告发布', `perms` = 'sys:notice:publish', `sort` = 4 WHERE `id` = 200604;

-- ---------------------------------------------------------------------------
-- 6. ADMIN 授权
-- ---------------------------------------------------------------------------
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, m.`id` FROM `sys_menu` m
WHERE m.`id` IN (3010, 301001, 301002, 301003, 200601, 200602, 200603, 200604)
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = 1 AND rm.`menu_id` = m.`id`);

-- 普通角色 USER 不授权：前台注册用户只需要 AI 助手，
-- 数据字典与公告是后台运营的事——权限宁可给少，不能给多。

-- ---------------------------------------------------------------------------
-- 7. 字典种子数据
-- ---------------------------------------------------------------------------
INSERT INTO `sys_dict_type` (`id`, `dict_name`, `dict_type`, `status`, `remark`, `create_by`, `create_time`)
SELECT 1, '用户性别', 'sys_user_gender', 0, '内置：sys_user.gender 的取值说明', 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_type` WHERE `dict_type` = 'sys_user_gender');

INSERT INTO `sys_dict_type` (`id`, `dict_name`, `dict_type`, `status`, `remark`, `create_by`, `create_time`)
SELECT 2, '通用状态', 'sys_common_status', 0, '内置：各表 status 字段通用取值（0正常 1停用）', 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_type` WHERE `dict_type` = 'sys_common_status');

INSERT INTO `sys_dict_type` (`id`, `dict_name`, `dict_type`, `status`, `remark`, `create_by`, `create_time`)
SELECT 3, '公告类型', 'sys_notice_type', 0, '内置：公告管理页面直接引用这个字典渲染类型列', 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_type` WHERE `dict_type` = 'sys_notice_type');

INSERT INTO `sys_dict_type` (`id`, `dict_name`, `dict_type`, `status`, `remark`, `create_by`, `create_time`)
SELECT 4, '是否', 'sys_yes_no', 0, '内置：通用是非选项', 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_type` WHERE `dict_type` = 'sys_yes_no');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_user_gender', '未知', '0', 'info',    0, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_user_gender' AND `item_value` = '0');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_user_gender', '男', '1', 'primary', 1, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_user_gender' AND `item_value` = '1');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_user_gender', '女', '2', 'danger',  2, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_user_gender' AND `item_value` = '2');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_common_status', '正常', '0', 'success', 0, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_common_status' AND `item_value` = '0');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_common_status', '停用', '1', 'info', 1, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_common_status' AND `item_value` = '1');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_notice_type', '通知', '1', 'info',    0, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_notice_type' AND `item_value` = '1');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_notice_type', '公告', '2', 'warning', 1, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_notice_type' AND `item_value` = '2');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_yes_no', '是', 'Y', 'success', 0, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_yes_no' AND `item_value` = 'Y');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_yes_no', '否', 'N', 'info', 1, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_yes_no' AND `item_value` = 'N');

-- ---------------------------------------------------------------------------
-- 8. 演示公告（一条已发布置顶、一条草稿，方便课上直接看效果）
-- ---------------------------------------------------------------------------
INSERT INTO `sys_notice` (`notice_title`, `notice_type`, `notice_content`, `publish_status`, `is_top`,
                          `start_time`, `end_time`, `publish_time`, `publisher_id`, `status`, `create_by`, `create_time`)
SELECT 'RAG 知识库上线通知', 2,
       'RAG 知识库演示环境已上线。前台注册用户登录后即可在「AI 助手」中提问，答案会附带引用来源；后台管理用户可在「数据字典」维护系统枚举。',
       1, 1, NULL, NULL, NOW(), 1001, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_notice` WHERE `notice_title` = 'RAG 知识库上线通知');

INSERT INTO `sys_notice` (`notice_title`, `notice_type`, `notice_content`, `publish_status`, `is_top`,
                          `start_time`, `end_time`, `publish_time`, `publisher_id`, `status`, `create_by`, `create_time`)
SELECT '国庆值班安排（草稿，演示用）', 1,
       '这条是草稿，前台看不到。在公告管理里点「发布」后才会出现在 AI 助手页顶部，可用来演示状态流转。',
       0, 0, NULL, NULL, NULL, NULL, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_notice` WHERE `notice_title` = '国庆值班安排（草稿，演示用）');

-- ============================================================================
--  验证
--    SELECT id, parent_id, menu_name, menu_type, path, perms FROM sys_menu
--      WHERE id IN (3010,301001,301002,301003,2006,200601,200602,200603,200604)
--      ORDER BY id;                                                   -- 应有 9 行
--    SELECT dict_type, count(*) FROM sys_dict_item GROUP BY dict_type;-- 3/2/2/2
--    SELECT id, notice_title, publish_status, is_top FROM sys_notice; -- 2 行
-- ============================================================================
-- ============================================================================
--  73_add_crawl_menu.sql —— 增量：采集管理补齐按钮权限点
--  数据库：rag_auth（MySQL）     归属菜单：2004 采集管理（/admin/crawl）
--
--  执行：docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 < sql/73_add_crawl_menu.sql
--
--  背景：2004 菜单和 200401(新增) / 200402(立即执行) 是早期建的，
--        采集管理真正开发时发现还缺"修改 / 删除 / 查看执行日志"三个动作。
--        权限点必须与接口一一对应——后端拦截靠 perms，前端按钮靠 hasPerm，
--        两边读的是同一份 sys_menu.perms。
--
--  幂等：INSERT ... WHERE NOT EXISTS。
-- ============================================================================

USE `rag_auth`;

-- 1. 三个缺失的按钮权限点
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200403, 2004, '任务修改', 'F', NULL, 'crawl:task:edit',   NULL, 3, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200403);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200404, 2004, '任务删除', 'F', NULL, 'crawl:task:remove', NULL, 4, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200404);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200405, 2004, '执行日志', 'F', NULL, 'crawl:log:list',    NULL, 5, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200405);

-- 2. ADMIN 补授权（只补缺的）
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, m.`id` FROM `sys_menu` m
WHERE m.`id` IN (200403, 200404, 200405)
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = 1 AND rm.`menu_id` = m.`id`);

-- ============================================================================
--  验证
--    SELECT id, parent_id, menu_name, perms FROM sys_menu WHERE parent_id = 2004 ORDER BY id;
--    -- 应有 5 行：200401 200402 200403 200404 200405
--    SELECT count(*) FROM sys_role_menu WHERE role_id = 1 AND menu_id IN (200403,200404,200405);  -- 应为 3
-- ============================================================================
-- ============================================================================
-- 74_cleanup_and_quota.sql   （幂等，可重复执行）
-- 作用：
--   1. 删除阶段 0 遗留的 rag_biz 库 —— 公告已迁 rag_auth.sys_notice、
--      字典已迁 rag_auth.sys_dict_type / sys_dict_item，rag-biz 模块已从工程移除；
--      留着两套字典表学生必然混淆，这里连库一起删干净。
--   2. 新建 rag_ai.ai_quota（用户配额表），Day 8「流量管理」的落库侧：
--      token 计量先写这张表，Redis 只做高频计数与拦截，两者配合使用。
-- ============================================================================

-- 1. 清理遗留库（IF EXISTS 保证幂等）
DROP DATABASE IF EXISTS `rag_biz`;

USE `rag_ai`;

-- 2. 用户配额表
CREATE TABLE IF NOT EXISTS `ai_quota` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`        BIGINT       NOT NULL                COMMENT '用户 ID',
    `daily_limit`    BIGINT       NOT NULL DEFAULT 100000 COMMENT '每日 token 上限',
    `daily_used`     BIGINT       NOT NULL DEFAULT 0      COMMENT '当日已用 token',
    `quota_date`     DATE         NOT NULL                COMMENT '计数归属日期（跨天自动归零）',
    `total_used`     BIGINT       NOT NULL DEFAULT 0      COMMENT '累计已用 token（不归零）',
    `status`         TINYINT      NOT NULL DEFAULT 1      COMMENT '状态：1 启用 0 停用（停用即禁止调用）',
    `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`    DATETIME              DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_quota_user` (`user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci
  COMMENT = 'AI 用量配额（Day 8 流量管理：落库侧账本，Redis 做高频计数）';

-- 3. 给种子用户初始化配额（幂等：只补缺失用户；naruto/1001 与三条前台用户）
INSERT INTO `ai_quota` (`user_id`, `quota_date`)
SELECT u.`id`, CURDATE()
FROM `rag_auth`.`sys_user` u
WHERE u.`deleted` = 0
  AND NOT EXISTS (SELECT 1 FROM `ai_quota` q WHERE q.`user_id` = u.`id`);

-- 验证：
--   SHOW DATABASES LIKE 'rag_biz';          -- 应无结果
--   SELECT user_id, daily_limit FROM ai_quota; -- 条数 = sys_user 未删除用户数

-- ============================================================================
-- 81_reorg_menu.sql —— 按功能域重组后台菜单树（与 sql/81_reorg_menu.sql 保持同步）
--
-- 早期菜单是「一个平铺目录 2000 + 9 个同级页面」，那是按开发顺序长出来的。
-- 本次重组为 7 个根（前台服务 + 6 个后台目录）、两层结构：
--   系统管理 / 模型管理 / 知识库 / 会话管理 / 数据采集 / 统计分析
--
-- 三条原则：
--   1. 老菜单 UPDATE 改造不 DELETE 重建——sys_role_menu 引用 id，重建会丢授权；
--   2. 一级目录 path 只是 el-sub-menu 的 index，不参与路由，可取自"域根"；
--   3. F 类权限点可以升级为 C 类页面（200704 日志管理、200205 场景管理），
--      perms 不变，已登录用户的权限判断不用改。
-- ============================================================================
USE `rag_auth`;

-- 1. 停用老目录（status 会被 selectByUserId 过滤，数据保留便于回退）
UPDATE `sys_menu`
SET `status` = 1, `menu_name` = '后台管理（已重组，停用）'
WHERE `id` = 2000;

-- 2. 一级目录（2007 由 C 类占位页升级为 M 类目录）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (2007, 0, '系统管理', 'M', '/admin/system', 'sys:manage', 'Tools', 1, 0, 0, 1, NOW()),
       (3100, 0, '模型管理', 'M', '/admin/ai', NULL, 'Cpu', 2, 0, 0, 1, NOW()),
       (3200, 0, '知识库', 'M', '/admin/knowledge', NULL, 'Collection', 3, 0, 0, 1, NOW()),
       (3300, 0, '会话管理', 'M', '/admin/chat', NULL, 'ChatDotRound', 4, 0, 0, 1, NOW()),
       (3400, 0, '数据采集', 'M', '/admin/collect', NULL, 'Download', 5, 0, 0, 1, NOW()),
       (3500, 0, '统计分析', 'M', '/admin/stats', NULL, 'DataLine', 6, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- 3. 系统管理（7 个页面；2010 部门管理新增，200704 操作日志 F → 日志管理 C）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (2010, 2007, '部门管理', 'C', '/admin/dept', 'sys:dept:list', 'OfficeBuilding', 1, 0, 0, 1, NOW()),
       (2005, 2007, '用户管理', 'C', '/admin/user', 'sys:user:list', 'User', 2, 0, 0, 1, NOW()),
       (2008, 2007, '角色管理', 'C', '/admin/role', 'sys:role:list', 'UserFilled', 3, 0, 0, 1, NOW()),
       (2009, 2007, '菜单管理', 'C', '/admin/menu', 'sys:menu:list', 'Menu', 4, 0, 0, 1, NOW()),
       (3010, 2007, '数据字典', 'C', '/admin/dict', 'sys:dict:list', 'Notebook', 5, 0, 0, 1, NOW()),
       (2006, 2007, '公告管理', 'C', '/admin/notice', 'sys:notice:list', 'Bell', 6, 0, 0, 1, NOW()),
       (200704, 2007, '日志管理', 'C', '/admin/log', 'sys:log:list', 'Tickets', 7, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- 4. 模型管理（200205 场景配置 F → 场景管理 C）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (2002, 3100, '大模型管理', 'C', '/admin/model', 'ai:model:list', 'Cpu', 1, 0, 0, 1, NOW()),
       (200205, 3100, '场景管理', 'C', '/admin/model/scene', 'ai:scene:edit', 'SetUp', 2, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- 5. 知识库（3210 文档管理 perms 留空：与 2003 共用 kb:doc:list，避免 perms 重复）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (2003, 3200, '知识库管理', 'C', '/admin/kb', 'kb:doc:list', 'Collection', 1, 0, 0, 1, NOW()),
       (3210, 3200, '文档管理', 'C', '/admin/kb/doc', NULL, 'Document', 2, 0, 0, 1, NOW()),
       (3220, 3200, '分块管理', 'C', '/admin/kb/chunk', 'kb:chunk:list', 'Grid', 3, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- 6. 会话管理
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (3310, 3300, '会话管理', 'C', '/admin/session', 'chat:session:list', 'ChatLineSquare', 1, 0, 0, 1, NOW()),
       (3320, 3300, '消息管理', 'C', '/admin/session/message', 'chat:message:list', 'Message', 2, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- 7. 数据采集（2004 改名任务管理）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (3410, 3400, '数据抓取', 'C', '/admin/crawl/fetch', 'crawl:fetch:list', 'Aim', 1, 0, 0, 1, NOW()),
       (2004, 3400, '任务管理', 'C', '/admin/crawl', 'crawl:task:list', 'Download', 2, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- 7.1 MCP 工具（只读：工具清单 + 调用日志）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (3110, 3100, 'MCP 工具', 'C', '/admin/mcp', 'mcp:tool:list', 'Connection', 3, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- 8. 统计分析
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (2001, 3500, '统计大屏', 'C', '/admin/dashboard', 'sys:dashboard', 'DataBoard', 1, 0, 0, 1, NOW()),
       (3510, 3500, '模型统计', 'C', '/admin/stats/model', 'stats:model:list', 'TrendCharts', 2, 0, 0, 1, NOW()),
       (3520, 3500, '会话统计', 'C', '/admin/stats/session', 'stats:session:list', 'Histogram', 3, 0, 0, 1, NOW()),
       (3530, 3500, '场景统计', 'C', '/admin/stats/scene', 'stats:scene:list', 'PieChart', 4, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- 9. ADMIN 补全新菜单（只补缺的）
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, m.`id`
FROM `sys_menu` m
WHERE m.`id` IN (2007, 2010, 3100, 3110, 3200, 3300, 3400, 3500,
                 3210, 3220, 3310, 3320, 3410, 3510, 3520, 3530)
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = 1 AND rm.`menu_id` = m.`id`);

-- 10. 普通用户只保留前台：旧授权 (2,2001)(2,2002)(2,2003) 的父目录已改，
--     不清掉的话 buildMenuTree 会把"父节点不在结果集"的它们升为根节点，
--     普通用户登录会凭空多出后台菜单，点进去 403。
DELETE FROM `sys_role_menu`
WHERE `role_id` = 2
  AND `menu_id` NOT IN (1000, 1001);
