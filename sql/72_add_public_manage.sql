-- ============================================================================
-- 72_add_public_manage.sql —— 增量：公共配置功能（数据字典 + 公告管理）
-- 适用：已执行过 50/60/61/71 的存量库（rag_auth）
--
-- 变更点：
--   1. 新表 sys_dict_type / sys_dict_item（数据字典：类型 + 字典项两级）
--   2. 新表 sys_notice（公告：草稿 / 已发布 / 已下线 三态 + 有效期 + 置顶）
--   3. 「数据字典」挂在「后台管理」(2000) 下，排序 10，路径 /admin/dict
--   4. 「公告管理」(2006) 早已在「后台管理」下，本脚本只补 4 个按钮权限点
--   5. ADMIN 补授权 + 字典种子数据 + 两条演示公告
--
-- 幂等：建表用 CREATE TABLE IF NOT EXISTS，菜单/授权/种子用 WHERE NOT EXISTS。
-- ============================================================================

USE `rag_auth`;

-- ---------------------------------------------------------------------------
-- 1. 字典类型表
-- ---------------------------------------------------------------------------
-- 【为什么字典要拆成两张表】
-- 如果把"男/女""正常/停用"这些选项写死在代码或前端下拉里，
-- 运营想加一个"保密"就要改代码发版。字典表把"可选值"变成数据，
-- 加选项 = 后台点两下，不用发版。这是"配置优于编码"最便宜的落地方式。
--
-- 两级结构：dict_type 是"哪一类枚举"，dict_item 是"这类枚举有哪些取值"。
-- 关联字段用 dict_type（字符串编码）而不是 type_id（物理 ID）：
-- 代码里要写 @DictType("sys_user_gender")，用编码可读、可跨库、可导出；
-- 也正因为如此，dict_type 编码必须全局唯一且创建后不可改。
CREATE TABLE IF NOT EXISTS `sys_dict_type` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '字典类型ID',
    `dict_name`   VARCHAR(100) NOT NULL                COMMENT '字典名称，如 用户性别',
    `dict_type`   VARCHAR(100) NOT NULL                COMMENT '字典编码，如 sys_user_gender（代码里引用这个，创建后不可改）',
    `status`      TINYINT      NOT NULL DEFAULT 0      COMMENT '状态：0正常 1停用（停用后下拉不再返回其字典项）',
    `remark`      VARCHAR(500)          DEFAULT NULL   COMMENT '备注',
    `deleted`     TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`   BIGINT                DEFAULT NULL   COMMENT '创建人ID',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`   BIGINT                DEFAULT NULL   COMMENT '更新人ID',
    `update_time` DATETIME              DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_dict_type` (`dict_type`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '字典类型表';

-- ---------------------------------------------------------------------------
-- 2. 字典项表
-- ---------------------------------------------------------------------------
-- 【item_value 为什么用 VARCHAR 而不是 INT】
-- 枚举值不一定是数字：Y/N、SUCCESS/FAIL、PDF/DOCX 都是字符串。
-- 统一存字符串，由使用方按需转换，字典层不预设业务语义。
--
-- 【唯一索引为什么是 (dict_type, item_value) 复合】
-- "1" 这个值在 sys_user_gender 里是"男"，在 sys_common_status 里是"正常"，
-- 不同字典类型下允许重复；同一类型下重复才是错误（下拉出现两个"男"）。
-- 所以唯一约束只能建在组合上，这也是逻辑外键的典型写法。
CREATE TABLE IF NOT EXISTS `sys_dict_item` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '字典项ID',
    `dict_type`   VARCHAR(100) NOT NULL                COMMENT '所属字典编码（逻辑关联 sys_dict_type.dict_type，不建物理外键）',
    `item_label`  VARCHAR(100) NOT NULL                COMMENT '显示名称，如 男',
    `item_value`  VARCHAR(100) NOT NULL                COMMENT '实际存库的值，如 1',
    `tag_type`    VARCHAR(20)           DEFAULT NULL   COMMENT '前端 el-tag 配色：success/info/warning/danger/primary，NULL=默认',
    `sort`        INT          NOT NULL DEFAULT 0      COMMENT '显示顺序',
    `is_default`  TINYINT      NOT NULL DEFAULT 0      COMMENT '是否默认选中：0否 1是（同一类型下应只有一个）',
    `status`      TINYINT      NOT NULL DEFAULT 0      COMMENT '状态：0正常 1停用',
    `remark`      VARCHAR(500)          DEFAULT NULL   COMMENT '备注',
    `deleted`     TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`   BIGINT                DEFAULT NULL   COMMENT '创建人ID',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`   BIGINT                DEFAULT NULL   COMMENT '更新人ID',
    `update_time` DATETIME              DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_type_value` (`dict_type`, `item_value`),
    KEY `idx_dict_type` (`dict_type`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '字典项表';

-- ---------------------------------------------------------------------------
-- 3. 公告表
-- ---------------------------------------------------------------------------
-- 【status 与 publish_status 的区别，课上必须讲清】
--   status          = 记录本身是否有效（0正常 1停用），全库统一语义；
--   publish_status  = 公告的业务生命周期（0草稿 1已发布 2已下线）。
-- 两个字段语义不同，不能合并。合并的后果：想"撤下"一条已发布公告时，
-- 分不清是"这条公告下架"还是"这条公告记录作废了"。
--
-- 【为什么要有 start_time / end_time】
-- 公告天然有时效：活动公告 10 月 1 日才生效，过期自动不展示。
-- 靠人工到点去点"下线"一定会漏，用时间窗 + 查询条件过滤才是可运维的写法。
CREATE TABLE IF NOT EXISTS `sys_notice` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '公告ID',
    `notice_title`   VARCHAR(100) NOT NULL                COMMENT '公告标题',
    `notice_type`    TINYINT      NOT NULL DEFAULT 1      COMMENT '公告类型：1通知 2公告（取值建议来自字典 sys_notice_type）',
    `notice_content` TEXT                  DEFAULT NULL   COMMENT '公告正文（富文本或纯文本）',
    `publish_status` TINYINT      NOT NULL DEFAULT 0      COMMENT '发布状态：0草稿 1已发布 2已下线',
    `is_top`         TINYINT      NOT NULL DEFAULT 0      COMMENT '是否置顶：0否 1是（前台横幅优先取置顶）',
    `start_time`     DATETIME              DEFAULT NULL   COMMENT '生效时间，NULL=立即生效',
    `end_time`       DATETIME              DEFAULT NULL   COMMENT '失效时间，NULL=永久有效',
    `publish_time`   DATETIME              DEFAULT NULL   COMMENT '首次发布时间',
    `publisher_id`   BIGINT                DEFAULT NULL   COMMENT '发布人ID',
    `view_count`     INT          NOT NULL DEFAULT 0      COMMENT '浏览次数（前台展示一次 +1）',
    `status`         TINYINT      NOT NULL DEFAULT 0      COMMENT '记录状态：0正常 1停用',
    `remark`         VARCHAR(500)          DEFAULT NULL   COMMENT '备注',
    `deleted`        TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0未删 1已删',
    `create_by`      BIGINT                DEFAULT NULL   COMMENT '创建人ID',
    `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`      BIGINT                DEFAULT NULL   COMMENT '更新人ID',
    `update_time`    DATETIME              DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_publish` (`publish_status`, `is_top`, `publish_time`),
    KEY `idx_time_window` (`start_time`, `end_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '公告表';

-- ---------------------------------------------------------------------------
-- 4. 菜单：数据字典（挂「后台管理」2000 下，排在最后）
-- ---------------------------------------------------------------------------
-- 【清理】昨天试写时留下一条 200703「字典管理」(F, sys:dict:list) 挂在"系统管理"下。
-- 它和本次的 3010「数据字典」权限点重复，且 F 类型不承载页面入口 —— 删掉。
-- 顺序仍是"先删关联、再删菜单"，否则 sys_role_menu 留孤儿记录。
DELETE FROM `sys_role_menu` WHERE `menu_id` = 200703;
DELETE FROM `sys_menu`      WHERE `id` = 200703;

-- 2000~2009 已占用，字典用 3010 段，和现有 ID 不冲突，也不打乱已有编号。
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `remark`, `create_by`, `create_time`)
SELECT 3010, 2000, '数据字典', 'C', '/admin/dict', NULL, 'sys:dict:list', 'Notebook', 10, 0, 0, '字典类型与字典项维护', 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 3010);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 301001, 3010, '字典新增', 'F', NULL, NULL, 'sys:dict:add', NULL, 1, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 301001);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 301002, 3010, '字典修改', 'F', NULL, NULL, 'sys:dict:edit', NULL, 2, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 301002);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 301003, 3010, '字典删除', 'F', NULL, NULL, 'sys:dict:remove', NULL, 3, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 301003);

-- ---------------------------------------------------------------------------
-- 5. 菜单：公告管理（2006 早在 2000 下，路径 /admin/notice，本脚本只补按钮）
-- ---------------------------------------------------------------------------
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200601, 2006, '公告新增', 'F', NULL, NULL, 'sys:notice:add', NULL, 1, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200601);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200602, 2006, '公告修改', 'F', NULL, NULL, 'sys:notice:edit', NULL, 2, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200602);

INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200603, 2006, '公告删除', 'F', NULL, NULL, 'sys:notice:remove', NULL, 3, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200603);

-- 发布/下线单独一个权限点：内容和上线是两类操作，运营可以只给发布权不给编辑权
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `path`, `component`, `perms`, `icon`, `sort`, `visible`, `status`, `create_by`, `create_time`)
SELECT 200604, 2006, '公告发布', 'F', NULL, NULL, 'sys:notice:publish', NULL, 4, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `id` = 200604);

-- 【校正】200601~200603 在昨天的试写中已插入过（200603 当时写成了"公告发布"），
-- 只靠 INSERT + NOT EXISTS 会把它跳过，留下两个 sys:notice:publish。
-- 这里显式纠正一次，脚本才能在任何历史状态的库上收敛到同一结果——
-- 增量脚本的价值就在于"重复执行结果不变"，不是"只跑一次对"。
UPDATE `sys_menu` SET `parent_id` = 2006, `menu_name` = '公告新增', `perms` = 'sys:notice:add',     `sort` = 1 WHERE `id` = 200601;
UPDATE `sys_menu` SET `parent_id` = 2006, `menu_name` = '公告修改', `perms` = 'sys:notice:edit',    `sort` = 2 WHERE `id` = 200602;
UPDATE `sys_menu` SET `parent_id` = 2006, `menu_name` = '公告删除', `perms` = 'sys:notice:remove',  `sort` = 3 WHERE `id` = 200603;
UPDATE `sys_menu` SET `parent_id` = 2006, `menu_name` = '公告发布', `perms` = 'sys:notice:publish', `sort` = 4 WHERE `id` = 200604;

-- ---------------------------------------------------------------------------
-- 6. ADMIN 授权
-- ---------------------------------------------------------------------------
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, m.`id` FROM `sys_menu` m
WHERE m.`id` IN (3010, 301001, 301002, 301003, 200601, 200602, 200603, 200604)
  AND NOT EXISTS (SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = 1 AND rm.`menu_id` = m.`id`);

-- 普通角色 USER 不授权：前台注册用户只需要 AI 助手，
-- 数据字典与公告是后台运营的事——权限宁可给少，不能给多。

-- ---------------------------------------------------------------------------
-- 7. 字典种子数据
-- ---------------------------------------------------------------------------
INSERT INTO `sys_dict_type` (`id`, `dict_name`, `dict_type`, `status`, `remark`, `create_by`, `create_time`)
SELECT 1, '用户性别', 'sys_user_gender', 0, '内置：sys_user.gender 的取值说明', 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_type` WHERE `dict_type` = 'sys_user_gender');

INSERT INTO `sys_dict_type` (`id`, `dict_name`, `dict_type`, `status`, `remark`, `create_by`, `create_time`)
SELECT 2, '通用状态', 'sys_common_status', 0, '内置：各表 status 字段通用取值（0正常 1停用）', 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_type` WHERE `dict_type` = 'sys_common_status');

INSERT INTO `sys_dict_type` (`id`, `dict_name`, `dict_type`, `status`, `remark`, `create_by`, `create_time`)
SELECT 3, '公告类型', 'sys_notice_type', 0, '内置：公告管理页面直接引用这个字典渲染类型列', 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_type` WHERE `dict_type` = 'sys_notice_type');

INSERT INTO `sys_dict_type` (`id`, `dict_name`, `dict_type`, `status`, `remark`, `create_by`, `create_time`)
SELECT 4, '是否', 'sys_yes_no', 0, '内置：通用是非选项', 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_type` WHERE `dict_type` = 'sys_yes_no');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_user_gender', '未知', '0', 'info',    0, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_user_gender' AND `item_value` = '0');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_user_gender', '男', '1', 'primary', 1, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_user_gender' AND `item_value` = '1');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_user_gender', '女', '2', 'danger',  2, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_user_gender' AND `item_value` = '2');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_common_status', '正常', '0', 'success', 0, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_common_status' AND `item_value` = '0');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_common_status', '停用', '1', 'info', 1, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_common_status' AND `item_value` = '1');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_notice_type', '通知', '1', 'info',    0, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_notice_type' AND `item_value` = '1');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_notice_type', '公告', '2', 'warning', 1, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_notice_type' AND `item_value` = '2');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_yes_no', '是', 'Y', 'success', 0, 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_yes_no' AND `item_value` = 'Y');

INSERT INTO `sys_dict_item` (`dict_type`, `item_label`, `item_value`, `tag_type`, `sort`, `is_default`, `status`, `create_by`, `create_time`)
SELECT 'sys_yes_no', '否', 'N', 'info', 1, 0, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_item` WHERE `dict_type` = 'sys_yes_no' AND `item_value` = 'N');

-- ---------------------------------------------------------------------------
-- 8. 演示公告（一条已发布置顶、一条草稿，方便课上直接看效果）
-- ---------------------------------------------------------------------------
INSERT INTO `sys_notice` (`notice_title`, `notice_type`, `notice_content`, `publish_status`, `is_top`,
                          `start_time`, `end_time`, `publish_time`, `publisher_id`, `status`, `create_by`, `create_time`)
SELECT 'RAG 知识库上线通知', 2,
       'RAG 知识库演示环境已上线。前台注册用户登录后即可在「AI 助手」中提问，答案会附带引用来源；后台管理用户可在「数据字典」维护系统枚举。',
       1, 1, NULL, NULL, NOW(), 1001, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_notice` WHERE `notice_title` = 'RAG 知识库上线通知');

INSERT INTO `sys_notice` (`notice_title`, `notice_type`, `notice_content`, `publish_status`, `is_top`,
                          `start_time`, `end_time`, `publish_time`, `publisher_id`, `status`, `create_by`, `create_time`)
SELECT '国庆值班安排（草稿，演示用）', 1,
       '这条是草稿，前台看不到。在公告管理里点「发布」后才会出现在 AI 助手页顶部，可用来演示状态流转。',
       0, 0, NULL, NULL, NULL, NULL, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_notice` WHERE `notice_title` = '国庆值班安排（草稿，演示用）');

-- ============================================================================
--  验证
--    SELECT id, parent_id, menu_name, menu_type, path, perms FROM sys_menu
--      WHERE id IN (3010,301001,301002,301003,2006,200601,200602,200603,200604)
--      ORDER BY id;                                                   -- 应有 9 行
--    SELECT dict_type, count(*) FROM sys_dict_item GROUP BY dict_type;-- 3/2/2/2
--    SELECT id, notice_title, publish_status, is_top FROM sys_notice; -- 2 行
-- ============================================================================
