-- ---------------------------------------------------------------------------
-- sql/79_ai_intent_rewrite.sql
-- 意图分流 + 指代改写：chat_message 加两列，并补一个联合索引供统计使用
-- 执行库：rag_ai（MySQL 3307）
-- ---------------------------------------------------------------------------

USE `rag_ai`;

-- MySQL 8 不支持 ADD COLUMN IF NOT EXISTS，用 information_schema 判断后动态执行
SET @has_intent := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'rag_ai' AND TABLE_NAME = 'chat_message' AND COLUMN_NAME = 'intent'
);
SET @sql := IF(@has_intent = 0,
    'ALTER TABLE `chat_message` ADD COLUMN `intent` VARCHAR(20) DEFAULT NULL COMMENT ''意图：kb_qa/chitchat/oos/clarify'' AFTER `msg_status`',
    'SELECT ''intent 列已存在'' AS msg');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_rq := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'rag_ai' AND TABLE_NAME = 'chat_message' AND COLUMN_NAME = 'rewritten_query'
);
SET @sql := IF(@has_rq = 0,
    'ALTER TABLE `chat_message` ADD COLUMN `rewritten_query` VARCHAR(500) DEFAULT NULL COMMENT ''改写后用于检索的问题（未改写为 NULL）'' AFTER `intent`',
    'SELECT ''rewritten_query 列已存在'' AS msg');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 统计"闲聊占比""改写命中率"要按 intent + 时间聚合
SET @has_idx := (
    SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = 'rag_ai' AND TABLE_NAME = 'chat_message' AND INDEX_NAME = 'idx_intent_time'
);
SET @sql := IF(@has_idx = 0,
    'ALTER TABLE `chat_message` ADD INDEX `idx_intent_time` (`intent`, `create_time`)',
    'SELECT ''idx_intent_time 已存在'' AS msg');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
