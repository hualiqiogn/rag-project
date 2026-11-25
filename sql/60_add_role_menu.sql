-- ============================================================================
-- 60_add_role_menu.sql —— 增量：角色管理升级为独立页面
-- 适用：已执行过 50_seed_auth.sql 的存量库（rag_auth）
-- 全新环境不用跑本脚本：50 号脚本已包含同样内容
--
-- 变更点：
--   1. 删除旧权限点 200701（"角色管理"F 按钮，挂在系统管理下）
--   2. 新增 C 类菜单 2008（/admin/role）+ 4 个按钮权限点
--   3. 给 ADMIN 授权全部新菜单
--   注意：menu 表有 UNIQUE 主键，用 INSERT ... SELECT ... WHERE NOT EXISTS 幂等化，
--         重复执行不会报错（脚本可重入是增量脚本的基本要求）
-- ============================================================================

USE `rag_auth`;

-- 1. 清理旧权限点及其授权关联
DELETE FROM `sys_role_menu` WHERE `menu_id` = 200701;
DELETE FROM `sys_menu`      WHERE `id`      = 200701;

-- 2. 新增角色管理页面菜单（M目录 2000 下，排在系统管理之后）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 2008, 2000, '角色管理', 'C', '/admin/role', 'sys:role:list', 'UserFilled', 8, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 2008);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200801, 2008, '角色新增', 'F', NULL, 'sys:role:add',        NULL, 1, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200801);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200802, 2008, '角色修改', 'F', NULL, 'sys:role:edit',       NULL, 2, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200802);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200803, 2008, '角色删除', 'F', NULL, 'sys:role:remove',     NULL, 3, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200803);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200804, 2008, '分配菜单', 'F', NULL, 'sys:role:assignMenu', NULL, 4, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200804);

-- 3. ADMIN 角色补授权（只补缺的，不重复插）
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, m.`id` FROM `sys_menu` m
WHERE m.`id` IN (2008, 200801, 200802, 200803, 200804)
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = 1 AND rm.`menu_id` = m.`id`);

-- ============================================================================
--  验证
--    SELECT id, menu_name, menu_type, perms FROM sys_menu WHERE id >= 2008;
--    -- 应有 5 行：2008(C) + 4 个 F
--    SELECT count(*) FROM sys_role_menu WHERE role_id = 1 AND menu_id >= 2008;
--    -- 应为 5
-- ============================================================================
