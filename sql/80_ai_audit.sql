-- ============================================================================
-- sql/80_ai_audit.sql —— 答案审核：chat_message 增加审核两列（幂等：列已存在则跳过）
-- 库：rag_ai
-- audit_status：0未审 1通过 2部分(有超出) 3未通过(已放行带标记)
--   非知识问答路径不走审核，落库时直接写 1（通过）——"未审"只留给历史脏数据
-- audit_reason：未通过的原因 / partially 的说明，前端拿它渲染警告条
-- ============================================================================
USE `rag_ai`;

SET @s := (SELECT IF(COUNT(*)=0,
                     "ALTER TABLE `chat_message` ADD COLUMN `audit_status` TINYINT NOT NULL DEFAULT 0
                     COMMENT '审核：0未审 1通过 2部分(有超出) 3未通过(已放行带标记)'",
                     "SELECT 1") FROM information_schema.columns
           WHERE table_schema='rag_ai' AND table_name='chat_message' AND column_name='audit_status');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s := (SELECT IF(COUNT(*)=0,
                     "ALTER TABLE `chat_message` ADD COLUMN `audit_reason` VARCHAR(500) DEFAULT NULL
                     COMMENT '审核意见：未通过的原因 / partially 的说明'",
                     "SELECT 1") FROM information_schema.columns
           WHERE table_schema='rag_ai' AND table_name='chat_message' AND column_name='audit_reason');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- chat_feedback 在 30 号脚本已建（uk_msg_user 一人一条 + idx_rating_time 差评趋势），本脚本不重复。
