-- ============================================================================
-- 61_add_menu_manage.sql —— 增量：菜单管理升级为独立页面
-- 适用：已执行过 50_seed_auth.sql + 60_add_role_menu.sql 的存量库（rag_auth）
-- 全新环境不用跑本脚本：50 号脚本已包含同样内容
--
-- 变更点：
--   1. 删除旧权限点 200702（"菜单管理"F 按钮，挂在系统管理 2007 下）
--   2. 新增 C 类菜单 2009（/admin/menu）+ 3 个按钮权限点
--   3. 给 ADMIN 授权全部新菜单
--
-- 幂等：INSERT ... WHERE NOT EXISTS 保证可重复执行；DELETE 幂等天然成立。
-- ============================================================================

USE `rag_auth`;

-- 1. 清理旧权限点及其授权关联
--    注意顺序：先删关联再删菜单，否则关联表会留下指向已删菜单的孤儿记录
DELETE FROM `sys_role_menu` WHERE `menu_id` = 200702;
DELETE FROM `sys_menu`      WHERE `id`      = 200702;

-- 2. 菜单管理页面（M目录 2000 下，排在角色管理之后）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 2009, 2000, '菜单管理', 'C', '/admin/menu', 'sys:menu:list', 'Menu', 9, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 2009);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200901, 2009, '菜单新增', 'F', NULL, 'sys:menu:add',    NULL, 1, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200901);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200902, 2009, '菜单修改', 'F', NULL, 'sys:menu:edit',   NULL, 2, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200902);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200903, 2009, '菜单删除', 'F', NULL, 'sys:menu:remove', NULL, 3, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200903);

-- 3. ADMIN 角色补授权（只补缺的，不重复插）
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, m.`id` FROM `sys_menu` m
WHERE m.`id` IN (2009, 200901, 200902, 200903)
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = 1 AND rm.`menu_id` = m.`id`);

-- ============================================================================
--  验证
--    SELECT id, parent_id, menu_name, menu_type, path, perms FROM sys_menu WHERE id >= 2009;
--    -- 应有 4 行：2009(C) + 3 个 F
--    SELECT count(*) FROM sys_menu WHERE id = 200702;              -- 应为 0
--    SELECT count(*) FROM sys_role_menu WHERE role_id = 1 AND menu_id >= 2009;  -- 应为 4
-- ============================================================================
