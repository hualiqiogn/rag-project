-- ============================================================================
--  81_reorg_menu.sql —— 增量：按「功能域」重组后台菜单树
--  数据库：rag_auth（MySQL）
--
--  执行：
--    docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 \
--      < sql/81_reorg_menu.sql
--
--  背景：
--    早期菜单是「一个平铺目录 2000 后台管理 + 9 个同级页面」，那是按
--    "先有哪个页面就加哪个"的顺序长出来的，不是按业务职责设计的。
--    功能补齐之后必须重组一次，否则菜单表达不出项目的业务结构——
--    面试/演示时用户看到的是 9 个平级菜单，说不出"你有几个功能域"。
--
--  重组后（目录 → 页面，固定两层，与前端 AdminLayout 的渲染能力一致）：
--    ├─ 前台服务        /             （不变）
--    │   └─ AI 助手     /chat
--    ├─ 系统管理        /admin/system （原 2007「系统管理」占位页升级为目录）
--    │   ├─ 部门管理    /admin/dept        ← 新增
--    │   ├─ 用户管理    /admin/user
--    │   ├─ 角色管理    /admin/role
--    │   ├─ 菜单管理    /admin/menu
--    │   ├─ 数据字典    /admin/dict
--    │   ├─ 公告管理    /admin/notice
--    │   └─ 日志管理    /admin/log         ← 原 F 权限点 200704 升级为页面
--    ├─ 模型管理        /admin/ai
--    │   ├─ 大模型管理  /admin/model
--    │   ├─ 场景管理    /admin/model/scene ← 原 F 权限点 200205 升级为页面
--    │   └─ MCP 工具    /admin/mcp         ← 工具清单 + 调用日志（只读）
--    ├─ 知识库          /admin/knowledge
--    │   ├─ 知识库管理  /admin/kb
--    │   ├─ 文档管理    /admin/kb/doc      ← 原先有路由无菜单，本次补上
--    │   └─ 分块管理    /admin/kb/chunk    ← 新增
--    ├─ 会话管理        /admin/chat
--    │   ├─ 会话管理    /admin/session         ← 新增
--    │   └─ 消息管理    /admin/session/message ← 新增
--    ├─ 数据采集        /admin/collect
--    │   ├─ 数据抓取    /admin/crawl/fetch ← 新增
--    │   └─ 任务管理    /admin/crawl       （原 2004「采集管理」更名并归位）
--    └─ 统计分析        /admin/stats
--        ├─ 统计大屏    /admin/dashboard
--        ├─ 模型统计    /admin/stats/model   ← 新增
--        ├─ 会话统计    /admin/stats/session ← 新增
--        └─ 场景统计    /admin/stats/scene   ← 新增
--
--  三条硬约束（写这个脚本时的取舍）：
--    1. 只动菜单与授权数据，不碰任何后端代码。菜单是数据，不是代码。
--    2. 一级目录的 path 只是 el-sub-menu 的 index（不参与路由跳转），
--       所以可以取 /admin/ai、/admin/chat 这类"域根"，不会和子页面抢路径。
--    3. 老菜单一律 UPDATE 改造、不 DELETE 重建——sys_role_menu 引用了 id，
--       删掉重建会丢掉已有授权，且 id 变化会让"回退"变成手工活。
--
--  幂等：全部走 INSERT ... ON DUPLICATE KEY UPDATE（主键 id 命中即改），
--        重复执行结果一致；DELETE 条件本身幂等。
-- ============================================================================

USE `rag_auth`;

-- ---------------------------------------------------------------------------
-- 1. 老「后台管理」目录停用
-- ---------------------------------------------------------------------------
-- 重组后一级目录有 6 个，2000 已经没有子节点了。留一个空目录在侧边栏
-- 只会让人以为"点进去还有东西"。停用（status=1）而不是删除：
-- status 会被 selectByUserId 过滤掉，菜单立刻消失，但数据还在，
-- 回退时把 status 改回 0 就完整复原。
UPDATE `sys_menu`
SET `status` = 1, `menu_name` = '后台管理（已重组，停用）'
WHERE `id` = 2000;

-- ---------------------------------------------------------------------------
-- 2. 一级目录
-- ---------------------------------------------------------------------------
-- 2007 原来是 C 类占位页（/admin/system），本次升级为 M 类目录：
-- 它本来就是"系统管理"这个域，升级比新建一个目录更省事，
-- 且原来挂在它下面的 200704（操作日志 F）不用改 parent。
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (2007, 0, '系统管理', 'M', '/admin/system', 'sys:manage', 'Tools', 1, 0, 0, 1, NOW()),
       (3100, 0, '模型管理', 'M', '/admin/ai', NULL, 'Cpu', 2, 0, 0, 1, NOW()),
       (3200, 0, '知识库', 'M', '/admin/knowledge', NULL, 'Collection', 3, 0, 0, 1, NOW()),
       (3300, 0, '会话管理', 'M', '/admin/chat', NULL, 'ChatDotRound', 4, 0, 0, 1, NOW()),
       (3400, 0, '数据采集', 'M', '/admin/collect', NULL, 'Download', 5, 0, 0, 1, NOW()),
       (3500, 0, '统计分析', 'M', '/admin/stats', NULL, 'DataLine', 6, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`),
                        `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`),
                        `path`      = VALUES(`path`),
                        `perms`     = VALUES(`perms`),
                        `icon`      = VALUES(`icon`),
                        `sort`      = VALUES(`sort`),
                        `visible`   = VALUES(`visible`),
                        `status`    = VALUES(`status`),
                        `deleted`   = 0;

-- ---------------------------------------------------------------------------
-- 3. 系统管理下的页面（7 个）
-- ---------------------------------------------------------------------------
-- 部门管理 2010：新页面（后端 sys_dept 早已有表，页面待补）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (2010, 2007, '部门管理', 'C', '/admin/dept', 'sys:dept:list', 'OfficeBuilding', 1, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- 已有页面只改 parent / sort（名称、path、perms 原样重申一遍，保证幂等可重跑）
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (2005, 2007, '用户管理', 'C', '/admin/user', 'sys:user:list', 'User', 2, 0, 0, 1, NOW()),
       (2008, 2007, '角色管理', 'C', '/admin/role', 'sys:role:list', 'UserFilled', 3, 0, 0, 1, NOW()),
       (2009, 2007, '菜单管理', 'C', '/admin/menu', 'sys:menu:list', 'Menu', 4, 0, 0, 1, NOW()),
       (3010, 2007, '数据字典', 'C', '/admin/dict', 'sys:dict:list', 'Notebook', 5, 0, 0, 1, NOW()),
       (2006, 2007, '公告管理', 'C', '/admin/notice', 'sys:notice:list', 'Bell', 6, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- 日志管理：200704 原本是挂在系统管理下的 F 按钮（只有 perms，没有页面）。
-- 本次升级为 C 类页面，perms 沿用 sys:log:list——权限点不变，
-- 已登录用户的 JWT 里判断逻辑完全不用改，只是多了一个能点进去的页面。
-- 这与 60/61 号脚本把「角色管理 / 菜单管理」从 F 升级为 C 是同一种做法。
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (200704, 2007, '日志管理', 'C', '/admin/log', 'sys:log:list', 'Tickets', 7, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- ---------------------------------------------------------------------------
-- 4. 模型管理下的页面（3 个）
-- ---------------------------------------------------------------------------
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (2002, 3100, '大模型管理', 'C', '/admin/model', 'ai:model:list', 'Cpu', 1, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- 场景管理：200205 原为 F（ai:scene:edit），升级为 C 类页面。
-- 说明：当前「场景配置」在模型管理页的第二个 tab 里已经能用；
-- 本次按菜单结构要求给它一个独立入口，页面先做占位，
-- 后续把 tab 内容拆成独立页面时不需要再动菜单与授权。
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (200205, 3100, '场景管理', 'C', '/admin/model/scene', 'ai:scene:edit', 'SetUp', 2, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- MCP 工具管理 3110：对外暴露的工具清单 + mcp_call_log 调用日志，只读页面。
-- 工具本身由 rag-mcp-server 的 @Tool 注解注册，页面不提供"启停开关"——
-- 数据库里放一个开关却控制不了真实注册行为，只会误导使用者。
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (3110, 3100, 'MCP 工具', 'C', '/admin/mcp', 'mcp:tool:list', 'Connection', 3, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- ---------------------------------------------------------------------------
-- 5. 知识库下的页面（3 个）
-- ---------------------------------------------------------------------------
-- 文档管理 3210 的 perms 故意留空：
--   /admin/kb 与 /admin/kb/doc 在业务上是"库"和"库里的文档"，共用
--   kb:doc:list 这一个权限点（历史原因，后端 KbController 的列表接口也用它）。
--   如果菜单再写一次同一个 perms，菜单管理页编辑时会报"权限标识已被占用"，
--   所以这里不填，可见性完全由 sys_role_menu 授权控制。
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (2003, 3200, '知识库管理', 'C', '/admin/kb', 'kb:doc:list', 'Collection', 1, 0, 0, 1, NOW()),
       (3210, 3200, '文档管理', 'C', '/admin/kb/doc', NULL, 'Document', 2, 0, 0, 1, NOW()),
       (3220, 3200, '分块管理', 'C', '/admin/kb/chunk', 'kb:chunk:list', 'Grid', 3, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- ---------------------------------------------------------------------------
-- 6. 会话管理下的页面（2 个）
-- ---------------------------------------------------------------------------
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (3310, 3300, '会话管理', 'C', '/admin/session', 'chat:session:list', 'ChatLineSquare', 1, 0, 0, 1, NOW()),
       (3320, 3300, '消息管理', 'C', '/admin/session/message', 'chat:message:list', 'Message', 2, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- ---------------------------------------------------------------------------
-- 7. 数据采集下的页面（2 个）
-- ---------------------------------------------------------------------------
-- 2004 原名「采集管理」，本次更名「任务管理」：它页面里就是任务 CRUD + 执行日志，
-- "采集管理"作为目录名更准确，页面名应该说到具体对象。
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (3410, 3400, '数据抓取', 'C', '/admin/crawl/fetch', 'crawl:fetch:list', 'Aim', 1, 0, 0, 1, NOW()),
       (2004, 3400, '任务管理', 'C', '/admin/crawl', 'crawl:task:list', 'Download', 2, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- ---------------------------------------------------------------------------
-- 8. 统计分析下的页面（4 个）
-- ---------------------------------------------------------------------------
-- 统计大屏是全量看板（概览 + 趋势 + 场景占比 + TOP 模型），
-- 三个专项统计页是它的下钻视角。菜单上并列，避免"大屏里点了下钻还要返回"。
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES (2001, 3500, '统计大屏', 'C', '/admin/dashboard', 'sys:dashboard', 'DataBoard', 1, 0, 0, 1, NOW()),
       (3510, 3500, '模型统计', 'C', '/admin/stats/model', 'stats:model:list', 'TrendCharts', 2, 0, 0, 1, NOW()),
       (3520, 3500, '会话统计', 'C', '/admin/stats/session', 'stats:session:list', 'Histogram', 3, 0, 0, 1, NOW()),
       (3530, 3500, '场景统计', 'C', '/admin/stats/scene', 'stats:scene:list', 'PieChart', 4, 0, 0, 1, NOW())
ON DUPLICATE KEY UPDATE `parent_id` = VALUES(`parent_id`), `menu_name` = VALUES(`menu_name`),
                        `menu_type` = VALUES(`menu_type`), `path` = VALUES(`path`),
                        `perms` = VALUES(`perms`), `icon` = VALUES(`icon`), `sort` = VALUES(`sort`),
                        `visible` = VALUES(`visible`), `status` = VALUES(`status`), `deleted` = 0;

-- ---------------------------------------------------------------------------
-- 9. 授权：ADMIN 补全新菜单
-- ---------------------------------------------------------------------------
-- 只补缺的，不覆盖已有分配（比如将来给 ADMIN 单独收掉某个菜单时，重跑本脚本不会加回来）
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, m.`id`
FROM `sys_menu` m
WHERE m.`id` IN (2007, 2010, 3100, 3110, 3200, 3300, 3400, 3500,
                 3210, 3220, 3310, 3320, 3410, 3510, 3520, 3530)
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = 1 AND rm.`menu_id` = m.`id`);

-- ---------------------------------------------------------------------------
-- 10. 授权：普通用户（role_id=2）只保留前台
-- ---------------------------------------------------------------------------
-- 【必须做这一步】50 号种子给 USER 授过 (2,2001)(2,2002)(2,2003) 三条旧授权。
-- 2001/2003 的 parent 本次改成了 3500/3200，而 USER 没有这些目录的授权，
-- AuthServiceImpl.buildMenuTree 对"父节点不在结果集"的节点会**升为根节点**——
-- 结果就是普通用户登录后侧边栏凭空多出「统计大屏」「知识库管理」，
-- 点进去 403。这不是假设，是菜单树最常见的"丢了半棵树 / 多了半棵树"现象。
DELETE FROM `sys_role_menu`
WHERE `role_id` = 2
  AND `menu_id` NOT IN (1000, 1001);

-- ============================================================================
--  验证
--    1. 菜单树（应看到 7 个根：前台服务 + 6 个后台目录）
--       SELECT id, parent_id, menu_name, menu_type, path, perms, sort
--       FROM sys_menu WHERE deleted = 0 AND menu_type <> 'F'
--       ORDER BY parent_id, sort, id;
--
--    2. 后台目录应恰好 6 个
--       SELECT count(*) FROM sys_menu
--       WHERE deleted = 0 AND status = 0 AND menu_type = 'M' AND parent_id = 0;
--       -- 期望 7（含前台服务 1000）
--
--    3. 每个目录下的页面数
--       SELECT parent_id, count(*) FROM sys_menu
--       WHERE deleted = 0 AND status = 0 AND menu_type = 'C' AND parent_id <> 0
--       GROUP BY parent_id;
--       -- 2007→7、3100→2、3200→3、3300→2、3400→2、3500→4
--
--    4. 老目录已停用
--       SELECT id, menu_name, status FROM sys_menu WHERE id = 2000;   -- status = 1
--
--    5. 普通用户不该有任何后台菜单
--       SELECT count(*) FROM sys_role_menu WHERE role_id = 2 AND menu_id > 1001;  -- 应为 0
--
--  注意：菜单与权限点在登录时写进 JWT 快照，改完库必须**重新登录**（或等 Token 过期）
--        才能看到新菜单。管理员也一样——这是无状态鉴权的代价，不是 bug。
-- ============================================================================
