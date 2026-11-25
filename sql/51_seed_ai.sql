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
