-- ============================================================================
--  75_add_ai_call_log.sql —— 模型调用明细表（rag_ai）
--
--  一次模型调用一行，靠 trace_id 把"一次提问"下的全部调用串起来
--  （问句向量化、主回答生成，后续还有改写、审核、重排）。
--
--  为什么不往 chat_message 上堆字段：
--    1）一次提问要调 2~4 次模型，而 chat_message 只有两行（问、答），塞不下；
--    2）调用明细是流水账，只增不改不删，所以不带 deleted / update_time——
--       加了反而给人"可以改"的错觉；
--    3）成本报表要按 scene / model / 时间聚合，独立表才有索引落脚点。
-- ============================================================================

USE `rag_ai`;

CREATE TABLE IF NOT EXISTS `ai_call_log` (
    `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `trace_id`          VARCHAR(64)  NOT NULL                COMMENT '链路ID：一次提问下的所有调用共用',
    `session_id`        VARCHAR(64)           DEFAULT NULL   COMMENT '会话ID（后台任务为空）',
    `user_id`           BIGINT                DEFAULT NULL   COMMENT '用户ID（系统任务为空）',
    `scene`             VARCHAR(32)  NOT NULL                COMMENT '场景：chat / embedding / rewrite / audit / rerank',
    `model_code`        VARCHAR(64)           DEFAULT NULL   COMMENT '实际调用的模型（不同场景可能不同模型）',
    `prompt_tokens`     INT          NOT NULL DEFAULT 0      COMMENT '输入token（embedding 为估算值）',
    `completion_tokens` INT          NOT NULL DEFAULT 0      COMMENT '输出token（embedding 恒为0）',
    `total_tokens`      INT          NOT NULL DEFAULT 0      COMMENT '合计token',
    `cost_time`         BIGINT       NOT NULL DEFAULT 0      COMMENT '耗时（毫秒）',
    `call_status`       TINYINT      NOT NULL DEFAULT 0      COMMENT '结果：0成功 1失败',
    `error_msg`         VARCHAR(500)          DEFAULT NULL   COMMENT '失败原因（入库前截断到500）',
    `create_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '落库时间',
    PRIMARY KEY (`id`),
    KEY `idx_trace_id` (`trace_id`),
    KEY `idx_scene_time` (`scene`, `create_time`),
    KEY `idx_user_time` (`user_id`, `create_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '模型调用明细表';

-- 验证：一次新提问之后，同一个 trace_id 应该能查到 2 行（embedding + chat）
-- select trace_id, scene, model_code, total_tokens, cost_time, call_status
-- from ai_call_log order by id desc limit 10;
