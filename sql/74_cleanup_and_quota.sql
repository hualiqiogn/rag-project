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
