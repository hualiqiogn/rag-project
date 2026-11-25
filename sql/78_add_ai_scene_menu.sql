-- ============================================================================
--  78_add_ai_scene_menu.sql —— 增量：大模型管理补「场景配置」按钮权限点
--  数据库：rag_auth（MySQL）     归属菜单：2002 大模型管理（/admin/model）
--
--  执行：docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 < sql/78_add_ai_scene_menu.sql
--
--  背景：本次在模型管理页里加了第二个 tab「场景配置」（场景 → 模型的绑定与排序）。
--        它是一个独立的写操作，权限粒度也应该独立：
--        只给"模型新增/修改"权限的人，不应该顺手改掉对话场景的降级顺序。
--
--  编码约定：ai:scene:edit（模块 ai，实体 scene，动作 edit）
--
--  幂等：INSERT ... WHERE NOT EXISTS，重复执行安全。
-- ============================================================================

USE `rag_auth`;

-- 1. 按钮权限点（menu_type='F'，visible=1 隐藏）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`,
                        `status`, `create_by`, `create_time`)
SELECT 200205, 2002, '场景配置', 'F', NULL, 'ai:scene:edit', NULL, 5, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200205);

-- 2. ADMIN 补授权（只补缺的，不覆盖已有分配）
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, 200205
WHERE NOT EXISTS (SELECT 1 FROM `sys_role_menu` WHERE `role_id` = 1 AND `menu_id` = 200205);

-- ============================================================================
--  验证
--    SELECT id, parent_id, menu_name, perms FROM sys_menu WHERE parent_id = 2002 ORDER BY id;
--    -- 应有 5 行：200201 200202 200203 200204 200205
--    SELECT count(*) FROM sys_role_menu WHERE role_id = 1 AND menu_id = 200205;  -- 应为 1
--
--  注意：权限点写进库之后，已登录用户的 Token 里冻结的还是旧权限，需要重新登录。
-- ============================================================================
