-- ============================================================================
--  83_fix_models.sql —— 模型配置补全与场景绑定修复（2026-12-04）
--  数据库：rag_ai（MySQL）
--
--  背景：
--    51 号种子写的是 qwen 系列，但 Nacos 里早已把 chat 切到 DeepSeek
--    （qwen 免费额度耗尽）。结果是 ai_model 表被清空后，ai_model_scene
--    的 6 条绑定全部指向不存在的模型 id —— 提问必报「没有可用的模型」。
--
--  本脚本做三件事（幂等，可重复跑）：
--    1. 补齐 6 条基础模型 + 1 条 DeepSeek-Chat（id=7，chat 主力）
--    2. 修正 is_default：chat 默认改为 DeepSeek
--    3. 重建场景绑定：chat/rewrite/audit → DeepSeek，embedding → 百炼
--
--  【所有 api_key 保持 NULL】——按用户要求留空，最后到管理页录入，
--    明文只在浏览器→后端这段出现，后端 AES-GCM 加密后写库。
-- ============================================================================

USE `rag_ai`;

-- ---------------------------------------------------------------------------
-- 1. 模型种子：INSERT IGNORE 保证重复跑不撞 uk_model(provider, model_code, model_type)
--    status：0=启用，1=停用；rerank(bge-m3/gte-rerank) 默认停用，避免没 Key 时拖垮链路
-- ---------------------------------------------------------------------------
INSERT IGNORE INTO `ai_model`
    (`id`, `model_name`, `model_code`, `provider`, `model_type`, `base_url`, `api_key`,
     `dimension`, `temperature`, `top_p`, `max_tokens`, `is_default`, `status`, `sort`, `remark`,
     `create_by`)
VALUES
    (1, '通义千问-Plus', 'qwen-plus', 'dashscope', 1,
     'https://dashscope.aliyuncs.com/compatible-mode', NULL, NULL, 0.70, 0.80, 2048, 0, 0, 2,
     '备用对话模型（百炼，填同一个百炼 Key 即可）', 1),
    (2, '通义千问-Max', 'qwen-max', 'dashscope', 1,
     'https://dashscope.aliyuncs.com/compatible-mode', NULL, NULL, 0.50, 0.80, 4096, 0, 0, 3,
     '效果更好但更贵，留作对比实验', 1),
    (3, '本地 Qwen3-8B', 'qwen3:8b', 'ollama', 1,
     'http://localhost:11434', NULL, NULL, 0.70, 0.90, 2048, 0, 1, 4,
     'Ollama 本地兜底：需本机起 Ollama，默认停用', 1),
    (4, '通义向量 v4', 'text-embedding-v4', 'dashscope', 2,
     'https://dashscope.aliyuncs.com/compatible-mode', NULL, 1024, NULL, NULL, NULL, 1, 0, 1,
     '默认 Embedding，1024 维，必须与 kb_knowledge.dimension 一致', 1),
    (5, '本地 bge-m3', 'bge-m3', 'ollama', 2,
     'http://localhost:11434', NULL, 1024, NULL, NULL, NULL, 0, 1, 2,
     '本地向量模型，默认停用（与 4 同时启用会注入歧义）', 1),
    (6, 'gte-rerank', 'gte-rerank', 'dashscope', 3,
     'https://dashscope.aliyuncs.com/compatible-mode', NULL, NULL, NULL, NULL, NULL, 0, 1, 1,
     '重排序模型，默认停用；要开精排先启用并填百炼 Key', 1),
    (7, 'DeepSeek-Chat', 'deepseek-chat', 'deepseek', 1,
     'https://api.deepseek.com', NULL, NULL, 0.70, 0.90, 2048, 1, 0, 1,
     'chat/rewrite/audit 主力，OpenAI 兼容协议，填 DeepSeek Key', 1);

-- ---------------------------------------------------------------------------
-- 2. 修正默认模型：一个 model_type 只有一个 is_default=1
--    chat 默认从 qwen-plus 切到 DeepSeek，和 Nacos 里的实际口径一致。
-- ---------------------------------------------------------------------------
UPDATE `ai_model` SET `is_default` = 0 WHERE `id` = 1 AND `model_type` = 1;
UPDATE `ai_model` SET `is_default` = 1 WHERE `id` = 7 AND `model_type` = 1;

-- ---------------------------------------------------------------------------
-- 3. 重建场景绑定
--    sort 小的先上，就是降级链顺序；没配 Key 的模型会被 SQL 自动过滤，
--    所以备用位放 qwen-plus——主模型 DeepSeek 挂了、备用又没填 Key 时，
--    降级链会自然缩短到只剩可用的那条，不会硬抛异常。
-- ---------------------------------------------------------------------------
DELETE FROM `ai_model_scene` WHERE `scene` IN ('chat', 'rewrite', 'audit', 'embedding', 'rerank');

INSERT INTO `ai_model_scene` (`scene`, `model_id`, `sort`) VALUES
    ('chat',      7, 1),   -- DeepSeek 主力
    ('chat',      1, 2),   -- qwen-plus 备用
    ('rewrite',   7, 1),   -- 改写复用 DeepSeek，省钱
    ('audit',     7, 1),   -- 审核同用 DeepSeek：一个 Key 走完全程
    ('embedding', 4, 1),   -- 向量化必须走百炼（DeepSeek 无 embedding 服务）
    ('rerank',    6, 1);   -- 精排预留，模型默认停用

-- ---------------------------------------------------------------------------
-- 4. 验证：has_key 全为 0 是正常的（等用户到管理页填）
--    SELECT s.scene, s.sort, m.model_name, m.provider, (m.api_key IS NOT NULL) AS has_key
--    FROM ai_model_scene s JOIN ai_model m ON m.id = s.model_id
--    ORDER BY s.scene, s.sort;
-- ============================================================================
