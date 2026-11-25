-- ============================================================================
--  71_add_user_type.sql —— sys_user 增加「用户类型」，区分后台管理用户与前台注册用户
--
--  适用环境：已经用旧版 10 号脚本建过库的环境（全新环境直接跑 10 号即可，不用跑本脚本）
--  幂等性：可重复执行。列/索引是否存在用 information_schema 判断，
--          数据插入用 NOT EXISTS 防重，跑两遍不会报错也不会插重复数据。
--
--  执行方式（注意中文编码，不要用 PowerShell 管道重定向）：
--    docker cp sql/71_add_user_type.sql rag-mysql:/tmp/71.sql
--    docker exec rag-mysql sh -c "mysql -uroot -p123456 --default-character-set=utf8mb4 rag_auth < /tmp/71.sql"
--
--  为什么用「单表 + 类型字段」而不是拆两张表：
--    两类用户的认证链路完全一致（账号密码 + BCrypt + 失败锁定 + JWT），
--    差异只在「归属」（后台用户挂部门）和「权限」（靠角色解决，已有 RBAC）。
--    拆表的代价是所有以 user_id 为外键的表（会话、收藏、报工记录……）
--    都要变成「两列外键 + 一列类型」，任何按用户查询的地方都得先判断类型。
-- ============================================================================

USE `rag_auth`;

-- ---------------------------------------------------------------------------
-- ① 加列：已存在则跳过
--    MySQL 8.0 没有 ADD COLUMN IF NOT EXISTS（那是 MariaDB 的语法），
--    只能用 information_schema 查一下再拼动态 SQL。
-- ---------------------------------------------------------------------------
SET @ddl := (SELECT IF(
        (SELECT COUNT(*)
         FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = 'rag_auth'
           AND TABLE_NAME = 'sys_user'
           AND COLUMN_NAME = 'user_type') = 0,
        'ALTER TABLE `sys_user` ADD COLUMN `user_type` TINYINT NOT NULL DEFAULT 1 COMMENT ''用户类型：1后台管理用户 2前台注册用户'' AFTER `username`',
        'DO 0'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------------
-- ② 加索引：列表页固定带 user_type 过滤，没有索引会全表扫
-- ---------------------------------------------------------------------------
SET @ddl := (SELECT IF(
        (SELECT COUNT(*)
         FROM information_schema.STATISTICS
         WHERE TABLE_SCHEMA = 'rag_auth'
           AND TABLE_NAME = 'sys_user'
           AND INDEX_NAME = 'idx_user_type') = 0,
        'ALTER TABLE `sys_user` ADD KEY `idx_user_type` (`user_type`)',
        'DO 0'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------------
-- ③ 存量数据：老库里所有账号都是后台账号，默认值 1 已经对了，这里不做改动。
--    如果把前台注册用户误标成了 1，用这条核对：
--      SELECT id, username, user_type FROM sys_user ORDER BY user_type, id;
-- ---------------------------------------------------------------------------

-- ---------------------------------------------------------------------------
-- ④ 补 3 条前台用户种子（密码 123456，与后台账号同一个 BCrypt 密文）
--    IF NOT EXISTS 的等价写法：INSERT ... SELECT ... WHERE NOT EXISTS
-- ---------------------------------------------------------------------------
INSERT INTO `sys_user` (`id`, `username`, `user_type`, `password`, `nickname`, `email`, `phone`,
                        `gender`, `dept_id`, `status`, `pwd_update_time`, `remark`, `create_by`, `create_time`)
SELECT 2001, 'hinata', 2,
       '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
       '日向雏田', 'hinata@konoha.com', '13900000001', 2, NULL, 0, NOW(), '前台注册用户示例', NULL, NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `sys_user` WHERE `id` = 2001)
  AND NOT EXISTS (SELECT 1 FROM `sys_user` WHERE `username` = 'hinata');

INSERT INTO `sys_user` (`id`, `username`, `user_type`, `password`, `nickname`, `email`, `phone`,
                        `gender`, `dept_id`, `status`, `pwd_update_time`, `remark`, `create_by`, `create_time`)
SELECT 2002, 'shikamaru', 2,
       '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
       '奈良鹿丸', 'shikamaru@konoha.com', '13900000002', 1, NULL, 0, NOW(), '前台注册用户示例', NULL, NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `sys_user` WHERE `id` = 2002)
  AND NOT EXISTS (SELECT 1 FROM `sys_user` WHERE `username` = 'shikamaru');

INSERT INTO `sys_user` (`id`, `username`, `user_type`, `password`, `nickname`, `email`, `phone`,
                        `gender`, `dept_id`, `status`, `pwd_update_time`, `remark`, `create_by`, `create_time`)
SELECT 2003, 'ino', 2,
       '$2a$10$wVrJHT0uwrEQJjZ2K1QBTuq6Knxk2P7r47Dljhdd60A2z9GTnuQkG',
       '山中井野', 'ino@konoha.com', '13900000003', 2, NULL, 0, NOW(), '前台注册用户示例', NULL, NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `sys_user` WHERE `id` = 2003)
  AND NOT EXISTS (SELECT 1 FROM `sys_user` WHERE `username` = 'ino');

-- ---------------------------------------------------------------------------
-- ⑤ 前台用户绑 USER 角色（role_id = 2）
--    正常流程里注册接口会自己绑，这里只是给种子数据补齐
-- ---------------------------------------------------------------------------
INSERT INTO `sys_user_role` (`user_id`, `role_id`)
SELECT u.id, 2
FROM `sys_user` u
WHERE u.id IN (2001, 2002, 2003)
  AND NOT EXISTS (SELECT 1 FROM `sys_user_role` ur WHERE ur.user_id = u.id AND ur.role_id = 2);

-- ---------------------------------------------------------------------------
-- ⑥ 校验（执行完肉眼看一眼）
-- ---------------------------------------------------------------------------
SELECT `user_type`, COUNT(*) AS cnt
FROM `sys_user`
WHERE `deleted` = 0
GROUP BY `user_type`;

SELECT u.id, u.username, u.user_type, HEX(u.nickname) AS hex_nickname, u.dept_id
FROM `sys_user` u
WHERE u.id IN (1001, 1002, 2001, 2002, 2003)
ORDER BY u.id;
