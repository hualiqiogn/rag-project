-- ============================================================================
--  82_kb_member.sql —— 知识库成员授权（rag_ingest 库，PostgreSQL）
--  归属服务：rag-ingest :8084
--
--  执行方式（存量库增量升级，幂等可重复跑）：
--    docker exec -i rag-pgvector psql -U postgres -d rag_ingest -f /dev/stdin < 82_kb_member.sql
--
--  权限模型：owner（创建者，自动写入）> editor（可写）> viewer（只读）。
--  知识库的编辑 / 删除 / 成员管理收口为"创建者或管理员"，
--  读取保持开放——成员列表不是敏感数据，写错人的代价才高。
-- ============================================================================

\connect rag_ingest

-- ---------------------------------------------------------------------------
-- 1. 成员表
--    CREATE TABLE IF NOT EXISTS：存量库增量升级不能 DROP 重建，跑多少遍都安全
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS kb_member (
    id          BIGSERIAL   PRIMARY KEY,
    kb_id       BIGINT      NOT NULL,
    user_id     BIGINT      NOT NULL,
    member_name VARCHAR(64),
    member_role VARCHAR(20) NOT NULL DEFAULT 'viewer',
    create_by   BIGINT,
    create_time TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_kb_member UNIQUE (kb_id, user_id)
);

COMMENT ON TABLE  kb_member           IS '知识库成员授权表：一行 = 某人对某个库拥有某种角色';
COMMENT ON COLUMN kb_member.kb_id     IS '知识库主键，逻辑关联 kb_knowledge.id';
COMMENT ON COLUMN kb_member.user_id   IS '成员用户主键，逻辑关联 auth 库 sys_user.id（跨库逻辑关联，无外键）';
COMMENT ON COLUMN kb_member.member_name IS '成员昵称快照：ingest 查不到 auth 库，授权时由前端带入冗余存储';
COMMENT ON COLUMN kb_member.member_role IS '角色：owner（创建者，仅建库时自动写入）/ editor（可写）/ viewer（只读）';
COMMENT ON COLUMN kb_member.create_by   IS '授权操作人';
COMMENT ON COLUMN kb_member.create_time IS '授权时间';

-- 成员维度的索引：将来做"我参与的知识库"列表要用
CREATE INDEX IF NOT EXISTS idx_kb_member_user ON kb_member (user_id);

-- 【课堂强调】uk_kb_member(kb_id, user_id) 是重复授权的最后防线：
-- 应用层先查再插只是为了把数据库异常翻译成 409 人话，
-- 两个请求并发授权同一人时，靠的就是这个唯一约束。

-- ---------------------------------------------------------------------------
-- 2. 存量数据回填：把现有知识库的 owner_id 补成 owner 成员记录
--    没有这一步，建表前创建的库全是"无主"状态，创建者反而改不了自己的库。
--    ON CONFLICT DO NOTHING：重复跑不会撞 uk_kb_member。
-- ---------------------------------------------------------------------------
INSERT INTO kb_member (kb_id, user_id, member_name, member_role, create_by)
SELECT k.id, k.owner_id, NULL, 'owner', k.owner_id
FROM kb_knowledge k
WHERE k.deleted = 0
  AND k.owner_id IS NOT NULL
ON CONFLICT (kb_id, user_id) DO NOTHING;

-- ---------------------------------------------------------------------------
-- 3. 验证
--    select kb_id, user_id, member_role from kb_member order by kb_id;
--    -- 每个未删除的库应至少有一条 owner 记录
-- ============================================================================
