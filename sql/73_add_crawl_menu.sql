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
