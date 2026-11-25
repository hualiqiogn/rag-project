-- ============================================================================
--  77_ai_model_scene.sql —— 增量：场景 → 模型映射（一个场景可绑多个，按 sort 组降级链）
--  数据库：rag_ai（MySQL）
--  执行：docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 < sql/77_ai_model_scene.sql
--
--  为什么需要这张表：
--    ai_model 只回答"系统里有哪些模型"，回答不了"对话该用哪个、挂了换谁"。
--    模型名原先写死在 @Value 里，改一次要发版；有了映射表，"用哪个模型"从
--    配置文件里的一行变成表里的一行数据，改数据即可生效。
--
--  主键为什么是 (scene, model_id) 而不是 scene：
--    只按 scene 做唯一键，一个场景就只能绑一个模型，降级链无从谈起。
--    复合主键让 chat 能绑两行：sort=1 主力、sort=2 备用，order by sort 就是
--    一条天然的优先级队列。同一个模型也可以同时出现在多个场景（qwen-plus
--    既做 chat 也做 rewrite），这不是冗余，是复用。
--
--  幂等：建表用 IF NOT EXISTS，种子用 INSERT IGNORE，重复执行安全。
-- ============================================================================

USE `rag_ai`;

CREATE TABLE IF NOT EXISTS `ai_model_scene`
(
    `scene`       VARCHAR(32) NOT NULL COMMENT '场景：chat/rewrite/audit/embedding/rerank',
    `model_id`    BIGINT      NOT NULL COMMENT 'ai_model.id',
    `sort`        INT         NOT NULL DEFAULT 0 COMMENT '同场景内的优先顺序，小的先上（降级链靠它）',
    `update_time` DATETIME             DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`scene`, `model_id`),
    KEY `idx_scene_sort` (`scene`, `sort`),
    KEY `idx_model` (`model_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
    COMMENT = '场景→模型映射：一个场景可配多个，按 sort 组成降级链';

-- 种子：主用 + 备用。前提是先执行过 51_seed_ai.sql（模型 id 1~6 已存在）。
-- 场景只绑"现在真的会调"的四类；rewrite/audit 属于后续阶段，先留映射不写代码。
INSERT IGNORE INTO `ai_model_scene` (`scene`, `model_id`, `sort`)
VALUES ('chat', 1, 1),      -- qwen-plus  主力
       ('chat', 2, 2),      -- qwen-max   备用（主模型挂了顶上去）
       ('rewrite', 1, 1),   -- 改写复用 plus：省钱，且改写质量差异不明显
       ('audit', 2, 1),     -- 审核用 max：裁判要比被裁判的强，这点钱不能省
       ('embedding', 4, 1), -- text-embedding-v4
       ('rerank', 6, 1);    -- gte-rerank（阶段 4 检索优化时启用）

-- ============================================================================
--  验证
--    SELECT s.scene, s.sort, m.model_name, m.model_code, m.provider,
--           (m.api_key IS NOT NULL) AS has_key
--    FROM ai_model_scene s JOIN ai_model m ON m.id = s.model_id
--    ORDER BY s.scene, s.sort;
--
--  注意：种子里的模型 api_key 都是 NULL，路由层会过滤掉"没配 Key"的模型。
--       所以执行完这张表之后，必须先去大模型管理页把 qwen-plus 的 Key 填上，
--       否则提问会得到「没有可用的模型，请先到大模型管理里配置」。
-- ============================================================================
