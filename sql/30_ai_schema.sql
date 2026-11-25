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
    `create_time`      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_session_time` (`session_id`, `create_time`),
    KEY `idx_user_id` (`user_id`)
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
