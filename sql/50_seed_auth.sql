-- ============================================================================
--  50_seed_auth.sql —— rag_auth 种子数据
--
--  两个演示账号（密码都是 123456）：
--    naruto / 123456  → 超级管理员（ADMIN），能看后台全部菜单
--    sasuke / 123456  → 普通用户（USER），只能看到前台 AI 助手
--
--  用户ID 故意从 1001 开始：阶段 1 的 LoginController 里签发 Token 用的就是
--  1001L，接上数据库后不用改任何演示数据，学生不会觉得"对不上"。
--
--  密码哈希：$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG
--  已验证匹配明文 123456。BCrypt 是加盐哈希，同一个密码每次生成的结果都不同，
--  所以不要试图"看懂"这个字符串，只能靠 matches() 校验。
-- ============================================================================

USE `rag_auth`;

-- ---------------------------------------------------------------------------
-- 部门：一棵只有两层的树，够讲 ancestors 的用法
-- ---------------------------------------------------------------------------
INSERT INTO `sys_dept` (`id`, `parent_id`, `ancestors`, `dept_name`, `sort`, `leader`, `status`, `create_by`, `create_time`)
VALUES (100, 0, '0', '木叶村', 0, '纲手', 0, 1, NOW()),
       (101, 100, '0,100', '第七班', 1, '卡卡西', 0, 1, NOW()),
       (102, 100, '0,100', '情报部', 2, '鹿丸', 0, 1, NOW());

-- ---------------------------------------------------------------------------
-- 角色
-- ---------------------------------------------------------------------------
INSERT INTO `sys_role` (`id`, `role_name`, `role_key`, `data_scope`, `sort`, `status`, `remark`, `create_by`, `create_time`)
VALUES (1, '超级管理员', 'ADMIN', 1, 0, 0, '拥有全部权限，可管理用户与模型', 1, NOW()),
       (2, '普通用户', 'USER', 3, 1, 0, '只能使用 AI 助手与查看公告，数据范围仅本人', 1, NOW());

-- ---------------------------------------------------------------------------
-- 用户（密码均为 123456）
--   1001~1003 为后台管理用户（user_type=1）：有部门、有角色，登录后进后台
--   2001~2003 为前台注册用户（user_type=2）：无部门、只挂 USER 角色，登录后只能进 AI 助手
--   两类用户共用同一张表、同一个登录接口，靠 user_type 隔离——分表的代价见 README
-- ---------------------------------------------------------------------------
INSERT INTO `sys_user` (`id`, `username`, `user_type`, `password`, `nickname`, `email`, `phone`, `gender`, `dept_id`,
                        `status`, `pwd_update_time`, `remark`, `create_by`, `create_time`)
VALUES (1001, 'naruto', 1,
        '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
        '漩涡鸣人', 'naruto@konoha.com', '13800000001', 1, 101,
        0, NOW(), '演示用管理员账号', 1, NOW()),
       (1002, 'sasuke', 1,
        '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
        '宇智波佐助', 'sasuke@konoha.com', '13800000002', 1, 101,
        0, NOW(), '演示用普通账号', 1, NOW()),
       (1003, 'sakura', 1,
        '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
        '春野樱', 'sakura@konoha.com', '13800000003', 2, 102,
        0, NOW(), '演示用已禁用账号（status=1，登录应被拒）', 1, NOW()),
       (2001, 'hinata', 2,
        '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
        '日向雏田', 'hinata@konoha.com', '13900000001', 2, NULL,
        0, NOW(), '前台注册用户示例', NULL, NOW()),
       (2002, 'shikamaru', 2,
        '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
        '奈良鹿丸', 'shikamaru@konoha.com', '13900000002', 1, NULL,
        0, NOW(), '前台注册用户示例', NULL, NOW()),
       (2003, 'ino', 2,
        '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
        '山中井野', 'ino@konoha.com', '13900000003', 2, NULL,
        0, NOW(), '前台注册用户示例', NULL, NOW());

UPDATE `sys_user` SET `status` = 1 WHERE `id` = 1003;

-- ---------------------------------------------------------------------------
-- 用户-角色
--   前台用户注册时由后端自动绑 USER(2)，不需要管理员手工分配
-- ---------------------------------------------------------------------------
INSERT INTO `sys_user_role` (`user_id`, `role_id`)
VALUES (1001, 1),
       (1002, 2),
       (1003, 2),
       (2001, 2),
       (2002, 2),
       (2003, 2);

-- ---------------------------------------------------------------------------
-- 菜单与权限点
--   M = 目录  C = 菜单  F = 按钮
--   path 与前端 router/index.js 的真实路由保持一致
-- ---------------------------------------------------------------------------
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
VALUES
-- 前台
(1000, 0,    '前台服务',   'M', '/',                 NULL,                 'ChatDotRound', 0, 0, 0, 1, NOW()),
(1001, 1000, 'AI 助手',    'C', '/chat',             'ai:chat',            'ChatLineRound', 0, 0, 0, 1, NOW()),

-- 后台目录
(2000, 0,    '后台管理',   'M', '/admin',            NULL,                 'Setting',      1, 0, 0, 1, NOW()),

-- 统计大屏
(2001, 2000, '统计大屏',   'C', '/admin/dashboard',  'sys:dashboard',      'DataLine',     1, 0, 0, 1, NOW()),

-- 大模型管理
(2002, 2000, '大模型管理', 'C', '/admin/model',      'ai:model:list',      'Cpu',          2, 0, 0, 1, NOW()),
(200201, 2002, '模型新增', 'F', NULL,                'ai:model:add',       NULL,           1, 1, 0, 1, NOW()),
(200202, 2002, '模型修改', 'F', NULL,                'ai:model:edit',      NULL,           2, 1, 0, 1, NOW()),
(200203, 2002, '模型删除', 'F', NULL,                'ai:model:remove',    NULL,           3, 1, 0, 1, NOW()),
(200204, 2002, '对话测试', 'F', NULL,                'ai:model:test',      NULL,           4, 1, 0, 1, NOW()),

-- 知识库管理
(2003, 2000, '知识库管理', 'C', '/admin/kb',         'kb:doc:list',        'Collection',   3, 0, 0, 1, NOW()),
(200301, 2003, '文档上传', 'F', NULL,                'kb:doc:upload',      NULL,           1, 1, 0, 1, NOW()),
(200302, 2003, '文档删除', 'F', NULL,                'kb:doc:remove',      NULL,           2, 1, 0, 1, NOW()),
(200303, 2003, '重建索引', 'F', NULL,                'kb:doc:reindex',     NULL,           3, 1, 0, 1, NOW()),

-- 采集管理
(2004, 2000, '采集管理',   'C', '/admin/crawl',      'crawl:task:list',    'Download',     4, 0, 0, 1, NOW()),
(200401, 2004, '任务新增', 'F', NULL,                'crawl:task:add',     NULL,           1, 1, 0, 1, NOW()),
(200402, 2004, '立即执行', 'F', NULL,                'crawl:task:run',     NULL,           2, 1, 0, 1, NOW()),

-- 用户管理
(2005, 2000, '用户管理',   'C', '/admin/user',       'sys:user:list',      'User',         5, 0, 0, 1, NOW()),
(200501, 2005, '用户新增', 'F', NULL,                'sys:user:add',       NULL,           1, 1, 0, 1, NOW()),
(200502, 2005, '用户修改', 'F', NULL,                'sys:user:edit',      NULL,           2, 1, 0, 1, NOW()),
(200503, 2005, '用户删除', 'F', NULL,                'sys:user:remove',    NULL,           3, 1, 0, 1, NOW()),
(200504, 2005, '重置密码', 'F', NULL,                'sys:user:resetPwd',  NULL,           4, 1, 0, 1, NOW()),
(200505, 2005, '分配角色', 'F', NULL,                'sys:user:assignRole', NULL,          5, 1, 0, 1, NOW()),

-- 公告管理
(2006, 2000, '公告管理',   'C', '/admin/notice',     'sys:notice:list',    'Bell',         6, 0, 0, 1, NOW()),
(200601, 2006, '公告新增', 'F', NULL,                'sys:notice:add',     NULL,           1, 1, 0, 1, NOW()),
(200602, 2006, '公告修改', 'F', NULL,                'sys:notice:edit',    NULL,           2, 1, 0, 1, NOW()),
(200603, 2006, '公告删除', 'F', NULL,                'sys:notice:remove',  NULL,           3, 1, 0, 1, NOW()),
(200604, 2006, '公告发布', 'F', NULL,                'sys:notice:publish', NULL,           4, 1, 0, 1, NOW()),

-- 角色管理（独立页面，C 类菜单；原先挂在系统管理下的 F 权限点已升级为页面）
(2008, 2000, '角色管理',   'C', '/admin/role',       'sys:role:list',      'UserFilled',   8, 0, 0, 1, NOW()),
(200801, 2008, '角色新增', 'F', NULL,                'sys:role:add',       NULL,           1, 1, 0, 1, NOW()),
(200802, 2008, '角色修改', 'F', NULL,                'sys:role:edit',      NULL,           2, 1, 0, 1, NOW()),
(200803, 2008, '角色删除', 'F', NULL,                'sys:role:remove',    NULL,           3, 1, 0, 1, NOW()),
(200804, 2008, '分配菜单', 'F', NULL,                'sys:role:assignMenu', NULL,          4, 1, 0, 1, NOW()),

-- 系统管理（占位页，子项暂时都是 F 权限点，阶段 9 逐个落页面）
(2007, 2000, '系统管理',   'C', '/admin/system',     'sys:manage',         'Tools',        7, 0, 0, 1, NOW()),
(200704, 2007, '操作日志', 'F', NULL,                'sys:log:list',       NULL,           4, 1, 0, 1, NOW()),

-- 菜单管理（独立页面；原先挂在系统管理下的 F 权限点 200702 已升级为 C 菜单 2009）
(2009, 2000, '菜单管理',   'C', '/admin/menu',       'sys:menu:list',      'Menu',         9, 0, 0, 1, NOW()),
(200901, 2009, '菜单新增', 'F', NULL,                'sys:menu:add',       NULL,           1, 1, 0, 1, NOW()),
(200902, 2009, '菜单修改', 'F', NULL,                'sys:menu:edit',      NULL,           2, 1, 0, 1, NOW()),
(200903, 2009, '菜单删除', 'F', NULL,                'sys:menu:remove',    NULL,           3, 1, 0, 1, NOW());

-- ---------------------------------------------------------------------------
-- 角色-菜单：ADMIN 全给，USER 只给前台
-- ---------------------------------------------------------------------------
-- ADMIN：全部菜单（用 select 自动展开，避免手写漏项）
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, `id` FROM `sys_menu` WHERE `deleted` = 0;

-- USER：只有"前台服务"和"AI 助手"
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
VALUES (2, 1000),
       (2, 1001);

-- 【课堂强调】给 ADMIN 授全部权限用 select 而不是手写 30 行 insert，
-- 这不是偷懒——手写的清单在新增菜单后必然漏授权，然后就会出现
-- "管理员点不进自己刚加的页面"这种很难查的问题。

-- ============================================================================
--  验证
--    select u.username, r.role_name from sys_user u
--      join sys_user_role ur on ur.user_id = u.id
--      join sys_role r on r.id = ur.role_id;
--  应看到 naruto→超级管理员、sasuke→普通用户、sakura→普通用户
--
--    select count(*) from sys_role_menu where role_id = 1;   -- 应为菜单总数
--    select count(*) from sys_role_menu where role_id = 2;   -- 应为 2
-- ============================================================================
