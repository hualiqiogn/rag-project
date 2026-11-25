-- ============================================================================
--  75_add_kb_menu.sql —— 增量：知识库管理补齐「库级」按钮权限点
--  数据库：rag_auth（MySQL）     归属菜单：2003 知识库管理（/admin/kb）
--
--  执行：docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 < sql/75_add_kb_menu.sql
--
--  背景：2003 及其下的 200301~200303 是文档维度的权限点
--        （kb:doc:list / kb:doc:upload / kb:doc:remove / kb:doc:reindex）。
--        本次上线的是「知识库本身」的增删改，属于另一类动作，
--        必须有自己的 perms——否则要么复用文档权限点（语义错位，
--        有上传权限的人等于自动获得建库权限），要么前端按钮无处可判。
--
--  编码约定：kb:kb:add / kb:kb:edit / kb:kb:remove
--        第一段是模块（kb），第二段是实体（kb = 知识库本身），第三段是动作。
--        与 kb:doc:* 区分开，读取时一眼能看出动的是"库"还是"文档"。
--
--  幂等：INSERT ... WHERE NOT EXISTS，重复执行安全。
-- ============================================================================

USE `rag_auth`;

-- 1. 三个缺失的按钮权限点（menu_type='F'，visible=1）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200304, 2003, '知识库新增', 'F', NULL, 'kb:kb:add',    NULL, 4, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200304);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200305, 2003, '知识库修改', 'F', NULL, 'kb:kb:edit',   NULL, 5, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200305);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200306, 2003, '知识库删除', 'F', NULL, 'kb:kb:remove', NULL, 6, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200306);

-- 2. ADMIN 补授权（只补缺的，不覆盖已有分配）
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, m.`id` FROM `sys_menu` m
WHERE m.`id` IN (200304, 200305, 200306)
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = 1 AND rm.`menu_id` = m.`id`);

-- ============================================================================
--  验证
--    SELECT id, parent_id, menu_name, perms FROM sys_menu WHERE parent_id = 2003 ORDER BY id;
--    -- 应有 6 行：200301 200302 200303 200304 200305 200306
--    SELECT count(*) FROM sys_role_menu WHERE role_id = 1 AND menu_id IN (200304,200305,200306);  -- 应为 3
--
--  注意：权限点写进库之后，已登录用户的 JWT 里冻结的还是旧权限，
--        需要重新登录（或等 Token 过期换新）才能在前端看到新按钮。
--        这是无状态鉴权的代价，不是 bug。
-- ============================================================================
