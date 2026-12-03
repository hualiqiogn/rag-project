-- ============================================================================
--  99_init_all_pg.sql —— PostgreSQL 一键建库（静态快照，生成于 2026-11-03）
--  全新环境只需这一个文件：
--    docker exec -i rag-pgvector psql -U postgres < sql/99_init_all_pg.sql
--  由 40（建表，建库段已改幂等）+ 41（运行时字段+种子）按序拼接，
--  改了单个脚本后重新拼接。40 号原脚本保留非幂等建库（全新实例用）。
-- ============================================================================
-- ============================================================================
--  40_ingest_schema_pg.sql —— rag_ingest 库（PostgreSQL 16 + pgvector）
--  归属服务：rag-ingest :8084
--
--  执行方式（容器内已有 psql）：
--    docker exec -i rag-pgvector psql -U postgres -f /dev/stdin < 40_ingest_schema_pg.sql
--  或先 docker exec -it rag-pgvector psql -U postgres 进去，再 \i 执行。
--
--  【为什么这个服务用 PG 而不是 MySQL】
--  向量检索（ANN）必须在数据库内部完成：给一个查询向量，按距离排序取 Top-K。
--  MySQL 没有原生向量类型和向量索引，只能用字符串硬算，百万级数据直接崩。
--  所以"知识库 + 向量"这一整块落在 PG，元数据和向量同库同表，
--  一次 SQL 就能既过滤元数据又算相似度，不需要跨库。
-- ============================================================================

-- 幂等建库：已存在则跳过（psql 的 \gexec 执行上面 SELECT 拼出的语句）
SELECT 'CREATE DATABASE rag_ingest WITH ENCODING ''UTF8'' TEMPLATE template0'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'rag_ingest')\gexec

\connect rag_ingest

-- pgvector：向量类型与向量索引（IVFFlat / HNSW）
CREATE EXTENSION IF NOT EXISTS vector;
-- pg_trgm：三元组模糊匹配，给"关键词检索"这条腿用的
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- ---------------------------------------------------------------------------
-- 1. 知识库表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS kb_knowledge;
CREATE TABLE kb_knowledge (
    id              BIGSERIAL    PRIMARY KEY,
    kb_name         VARCHAR(100) NOT NULL,
    kb_code         VARCHAR(50)  NOT NULL,
    description     TEXT,
    embedding_model VARCHAR(100) NOT NULL DEFAULT 'text-embedding-v4',
    dimension       INT          NOT NULL DEFAULT 1024,
    chunk_size      INT          NOT NULL DEFAULT 500,
    chunk_overlap   INT          NOT NULL DEFAULT 50,
    doc_count       INT          NOT NULL DEFAULT 0,
    chunk_count     INT          NOT NULL DEFAULT 0,
    status          SMALLINT     NOT NULL DEFAULT 0,
    owner_id        BIGINT,
    deleted         SMALLINT     NOT NULL DEFAULT 0,
    create_by       BIGINT,
    create_time     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by       BIGINT,
    update_time     TIMESTAMP,
    CONSTRAINT uk_kb_code UNIQUE (kb_code)
);

COMMENT ON TABLE  kb_knowledge IS '知识库表';
COMMENT ON COLUMN kb_knowledge.kb_name IS '知识库名称，如 医疗文献库';
COMMENT ON COLUMN kb_knowledge.kb_code IS '知识库编码（唯一，接口里用它而不是 id）';
COMMENT ON COLUMN kb_knowledge.embedding_model IS '建库时选定的向量模型——换模型必须重建索引，所以必须记住是谁建的';
COMMENT ON COLUMN kb_knowledge.dimension IS '向量维度，与 kb_chunk.embedding 的维度必须一致';
COMMENT ON COLUMN kb_knowledge.chunk_size IS '分块大小（字符数），本库所有文档按此策略切分';
COMMENT ON COLUMN kb_knowledge.chunk_overlap IS '块间重叠字符数，防止一句话被切断导致语义丢失';
COMMENT ON COLUMN kb_knowledge.doc_count IS '文档数（冗余统计，列表页免 count）';
COMMENT ON COLUMN kb_knowledge.chunk_count IS '分块数（冗余统计）';
COMMENT ON COLUMN kb_knowledge.status IS '状态：0正常 1停用';
COMMENT ON COLUMN kb_knowledge.deleted IS '逻辑删除：0未删 1已删';

-- 【课堂强调】embedding_model + dimension 必须跟着知识库走，
-- 不能全局配一个。因为库里已经存了 1024 维的向量，此时把模型换成 1536 维的，
-- 新文档和旧文档就没法比距离了（维度不同直接报错）。
-- 正确做法：换模型 = 新建知识库 + 全量重建，不能原地改。

-- ---------------------------------------------------------------------------
-- 1.1 知识库成员授权表（2026-11-30 新增，82 号脚本同步）
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS kb_member;
CREATE TABLE kb_member (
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

CREATE INDEX IF NOT EXISTS idx_kb_member_user ON kb_member (user_id);

-- 【课堂强调】uk_kb_member(kb_id, user_id) 是重复授权的最后防线：
-- 应用层先查再插只是为了把数据库异常翻译成 409 人话，
-- 两个请求并发授权同一人时，靠的就是这个唯一约束。

-- ---------------------------------------------------------------------------
-- 2. 文档表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS kb_document;
CREATE TABLE kb_document (
    id           BIGSERIAL    PRIMARY KEY,
    kb_id        BIGINT       NOT NULL,
    doc_name     VARCHAR(255) NOT NULL,
    doc_type     VARCHAR(20),
    file_path    VARCHAR(500),
    file_size    BIGINT,
    file_md5     CHAR(32),
    page_count   INT,
    status       SMALLINT     NOT NULL DEFAULT 0,
    chunk_count  INT          NOT NULL DEFAULT 0,
    error_msg    TEXT,
    source_type  SMALLINT     NOT NULL DEFAULT 1,
    source_url   VARCHAR(1000),
    deleted      SMALLINT     NOT NULL DEFAULT 0,
    create_by    BIGINT,
    create_time  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by    BIGINT,
    update_time  TIMESTAMP
);

COMMENT ON TABLE  kb_document IS '文档表';
COMMENT ON COLUMN kb_document.kb_id IS '所属知识库ID';
COMMENT ON COLUMN kb_document.doc_type IS '文件类型：pdf / docx / md / txt / html';
COMMENT ON COLUMN kb_document.file_path IS '存储路径（本地目录或对象存储 key）';
COMMENT ON COLUMN kb_document.file_md5 IS '文件MD5，用于秒传与重复上传检测';
COMMENT ON COLUMN kb_document.status IS '处理状态：0待处理 1解析中 2清洗/分块中 3向量化中 4完成 5失败（这就是一条状态机）';
COMMENT ON COLUMN kb_document.error_msg IS '失败原因，如 PDF 加密无法解析';
COMMENT ON COLUMN kb_document.source_type IS '来源：1本地上传 2采集入库';
COMMENT ON COLUMN kb_document.source_url IS '采集来源URL（source_type=2 时有值，引用溯源要用）';

CREATE INDEX idx_doc_kb ON kb_document (kb_id);
CREATE INDEX idx_doc_status ON kb_document (status);
CREATE INDEX idx_doc_md5 ON kb_document (kb_id, file_md5);

-- 【课堂强调】status 从 0→1→2/3 是一个状态机，必须用条件更新防并发：
--   update kb_document set status=1 where id=? and status=0
-- 影响行数为 0 说明别人已经在处理了，直接返回"处理中"。
-- 如果写成 update ... set status=1 where id=? 两个线程会同时解析同一份文档，
-- chunk 直接翻倍。这是异步任务最典型的坑。

-- ---------------------------------------------------------------------------
-- 3. 分块表（整个 RAG 的核心表）
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS kb_chunk;
CREATE TABLE kb_chunk (
    id             BIGSERIAL    PRIMARY KEY,
    kb_id          BIGINT       NOT NULL,
    doc_id         BIGINT       NOT NULL,
    chunk_index    INT          NOT NULL,
    content        TEXT         NOT NULL,
    content_length INT,
    tokens         INT,
    embedding      VECTOR(1024),
    metadata       JSONB,
    enabled        SMALLINT     NOT NULL DEFAULT 1,
    create_time    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE  kb_chunk IS '知识分块表（含向量）';
COMMENT ON COLUMN kb_chunk.doc_id IS '所属文档ID';
COMMENT ON COLUMN kb_chunk.chunk_index IS '块在文档内的序号，从 0 开始（拼接上下文时按它排序）';
COMMENT ON COLUMN kb_chunk.content IS '块文本内容';
COMMENT ON COLUMN kb_chunk.tokens IS 'token 数，用于控制上下文总长度不超模型上限';
COMMENT ON COLUMN kb_chunk.embedding IS '向量，维度必须与知识库 dimension 一致（本项目 1024）';
COMMENT ON COLUMN kb_chunk.metadata IS '元数据：{"page":3,"section":"第二章"} 等，用于过滤与展示';
COMMENT ON COLUMN kb_chunk.enabled IS '是否参与检索：0否 1是（下线某文档时不用物理删除）';

CREATE INDEX idx_chunk_doc ON kb_chunk (doc_id);
CREATE INDEX idx_chunk_kb ON kb_chunk (kb_id) WHERE enabled = 1;
-- 关键词检索那条腿：trigram 索引让 content ILIKE '%关键词%' 也能走索引
CREATE INDEX idx_chunk_content_trgm ON kb_chunk USING gin (content gin_trgm_ops);

-- 向量索引：HNSW，余弦距离
-- m=16：每个节点的邻居数，越大越准、内存越高
-- ef_construction=64：建索引时的搜索宽度，越大越准、建得越慢
CREATE INDEX idx_chunk_embedding_hnsw ON kb_chunk
    USING hnsw (embedding vector_cosine_ops) WITH (m = 16, ef_construction = 64);

-- 【课堂强调】向量索引有两种，选错了性能差一个数量级：
--   IVFFlat：先聚类再查，建得快，但必须"表里已有数据"才建得有意义，
--            且查询时要调 probes，召回率不稳。
--   HNSW  ：分层图，查询快、召回稳，可以直接在空表上建，代价是内存占用高。
-- 教学项目走 HNSW，因为学生导入几百条数据就能立刻感受到效果。
-- 另外：余弦距离（vector_cosine_ops）对应 <=> 操作符，
--   要算相似度就用 1 - (embedding <=> query_vec)。

-- ---------------------------------------------------------------------------
-- 4. 采集任务表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS crawl_task;
CREATE TABLE crawl_task (
    id            BIGSERIAL    PRIMARY KEY,
    task_name     VARCHAR(100) NOT NULL,
    source_type   VARCHAR(20)  NOT NULL DEFAULT 'api',
    source_url    VARCHAR(1000),
    cron_expr     VARCHAR(50),
    crawl_config  JSONB,
    kb_id         BIGINT,
    status        SMALLINT     NOT NULL DEFAULT 0,
    run_status    SMALLINT     NOT NULL DEFAULT 0,
    last_message  VARCHAR(500),
    last_run_time TIMESTAMP,
    next_run_time TIMESTAMP,
    total_count   INT          NOT NULL DEFAULT 0,
    success_count INT          NOT NULL DEFAULT 0,
    fail_count    INT          NOT NULL DEFAULT 0,
    deleted       SMALLINT     NOT NULL DEFAULT 0,
    create_by     BIGINT,
    create_time   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by     BIGINT,
    update_time   TIMESTAMP
);

COMMENT ON TABLE  crawl_task IS '采集任务表';
COMMENT ON COLUMN crawl_task.source_type IS '来源类型：api（PubMed 等开放接口）/ web（网页抓取）';
COMMENT ON COLUMN crawl_task.cron_expr IS '调度表达式，如 0 0 2 * * ?';
COMMENT ON COLUMN crawl_task.crawl_config IS '采集参数 JSON：{"maxItems":1000,"keywords":["diabetes"],"intervalMs":350}';
COMMENT ON COLUMN crawl_task.kb_id IS '采集结果入库到哪个知识库';
COMMENT ON COLUMN crawl_task.status IS '状态：0停用 1启用';
COMMENT ON COLUMN crawl_task.run_status IS '运行状态：0空闲 1执行中（条件更新抢占，防同一任务并发双跑）';
COMMENT ON COLUMN crawl_task.last_message IS '上次执行结果摘要，成功写条数，失败写原因';
COMMENT ON COLUMN crawl_task.total_count IS '累计采集条数';

CREATE INDEX idx_crawl_status ON crawl_task (status, next_run_time);

-- 【课堂强调】crawl_config 用 JSONB 而不是拆成一堆列，
-- 因为不同来源的参数完全不同（PubMed 要关键词+年份，网页要 CSS 选择器）。
-- 但要注意：需要"按某参数查询/排序"的字段不能放 JSON 里，
-- 那种情况还是要老老实实加列 + 索引。JSON 只放"只读不查"的配置。

-- ---------------------------------------------------------------------------
-- 5. 采集日志表
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS crawl_log;
CREATE TABLE crawl_log (
    id           BIGSERIAL   PRIMARY KEY,
    task_id      BIGINT      NOT NULL,
    url          VARCHAR(1000),
    crawl_status SMALLINT    NOT NULL DEFAULT 0,
    message      TEXT,
    item_count   INT         NOT NULL DEFAULT 0,
    cost_time    BIGINT      NOT NULL DEFAULT 0,
    crawl_time   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE  crawl_log IS '采集日志表';
COMMENT ON COLUMN crawl_log.crawl_status IS '结果：0成功 1失败';
COMMENT ON COLUMN crawl_log.item_count IS '本次采到的条数';

CREATE INDEX idx_crawllog_task_time ON crawl_log (task_id, crawl_time);

-- ============================================================================
--  验证：建完后执行这三句，应全部返回结果
--    \dt                              看 5 张表
--    \d kb_chunk                      看 embedding 列和索引
--    select '[1,2,3]'::vector;        验证 vector 类型可用
-- ============================================================================
-- ============================================================================
--  41_crawl_runtime_pg.sql —— 增量：采集任务增加运行态字段 + 种子数据
--  归属服务：rag-ingest :8084      数据库：rag_ingest（PostgreSQL）
--
--  执行：docker exec -i rag-pgvector psql -U postgres -f /dev/stdin < sql/41_crawl_runtime_pg.sql
--
--  为什么单独一个脚本，而不是改 40？
--  40_ingest_schema_pg.sql 是 DROP TABLE + CREATE 的全量重建脚本，
--  改它等于要求所有人都重建库、数据全丢。存量环境只能走增量 ALTER。
--  全新环境按 40 → 41 顺序执行，结果完全一致。
--
--  幂等：ADD COLUMN IF NOT EXISTS / CREATE INDEX IF NOT EXISTS / 种子用 WHERE NOT EXISTS。
-- ============================================================================

\connect rag_ingest

-- ---------------------------------------------------------------------------
-- 1. crawl_task 补两列
-- ---------------------------------------------------------------------------
ALTER TABLE crawl_task ADD COLUMN IF NOT EXISTS run_status   SMALLINT      NOT NULL DEFAULT 0;
ALTER TABLE crawl_task ADD COLUMN IF NOT EXISTS last_message VARCHAR(500);

COMMENT ON COLUMN crawl_task.run_status   IS '运行状态：0空闲 1执行中（条件更新抢占，防同一任务并发双跑）';
COMMENT ON COLUMN crawl_task.last_message IS '上次执行结果摘要，成功写"采集 3 条，入库 2 条，跳过 1 条"，失败写原因';

CREATE INDEX IF NOT EXISTS idx_crawl_run ON crawl_task (run_status);

-- 【课堂强调】run_status 不是"状态字段"，是"锁"。
-- 执行前 update crawl_task set run_status=1 where id=? and run_status=0，
-- 影响行数为 0 就说明别人已经在跑了，直接返回"任务正在执行"。
-- 只靠先 select 再 update 判断一定出事——两个请求同时 select 到 0，都会往下走。
-- 这和 kb_document 的 status 0→1 抢占是同一个套路，两处对照讲一次就够了。

-- ---------------------------------------------------------------------------
-- 2. 知识库种子（采集任务必须有落库目标，否则下拉框是空的，建不了任务）
-- ---------------------------------------------------------------------------
INSERT INTO kb_knowledge (kb_name, kb_code, description, embedding_model, dimension,
                          chunk_size, chunk_overlap, status, create_by, create_time)
SELECT '医疗文献库', 'medical', '糖尿病与代谢病相关文献，采集任务默认落库目标',
       'text-embedding-v4', 1024, 500, 50, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM kb_knowledge WHERE kb_code = 'medical');

INSERT INTO kb_knowledge (kb_name, kb_code, description, embedding_model, dimension,
                          chunk_size, chunk_overlap, status, create_by, create_time)
SELECT '技术文档库', 'tech', 'Spring / RAG 相关技术文档',
       'text-embedding-v4', 1024, 500, 50, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM kb_knowledge WHERE kb_code = 'tech');

-- ---------------------------------------------------------------------------
-- 3. 采集任务种子：三种来源各一条，打开页面就能点"立即执行"
-- ---------------------------------------------------------------------------
-- 3.1 mock：不依赖网络，课堂上一定成功的那条退路
INSERT INTO crawl_task (task_name, source_type, source_url, cron_expr, crawl_config,
                        kb_id, status, run_status, create_by, create_time)
SELECT '内置样例采集（mock）', 'mock', NULL, '0 0 3 * * ?',
       '{"count": 3, "topic": "糖尿病饮食管理"}'::jsonb,
       (SELECT id FROM kb_knowledge WHERE kb_code = 'medical'), 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM crawl_task WHERE task_name = '内置样例采集（mock）');

-- 3.2 api：Europe PMC 医学文献检索接口
--     为什么不用 PubMed：本机实测 eutils.ncbi.nlm.nih.gov 直接超时（61s，返回 000），
--     课堂上会一直转圈。Europe PMC 同为医学文献库，JSON 返回、带摘要，实测 2.5s。
INSERT INTO crawl_task (task_name, source_type, source_url, cron_expr, crawl_config,
                        kb_id, status, run_status, create_by, create_time)
SELECT 'Europe PMC 文献采集（api）', 'api',
       'https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=diabetes%20AND%20HAS_ABSTRACT:Y&format=json&pageSize=3&resultType=core',
       '0 0 2 * * ?',
       '{"itemsPath": "resultList.result", "titleField": "title", "contentField": "abstractText", "urlField": "doi", "urlPrefix": "https://doi.org/", "maxItems": 3}'::jsonb,
       (SELECT id FROM kb_knowledge WHERE kb_code = 'medical'), 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM crawl_task WHERE task_name = 'Europe PMC 文献采集（api）');

-- 3.3 web：抓 Spring Boot 参考文档的「Develop with Spring Boot」整章
--     单页模式（mode=single）：contentSelector 命中的整块正文算一条文档
INSERT INTO crawl_task (task_name, source_type, source_url, cron_expr, crawl_config,
                        kb_id, status, run_status, create_by, create_time)
SELECT 'Spring Boot 文档采集（web）', 'web',
       'https://docs.spring.io/spring-boot/reference/using/index.html',
       NULL,
       '{"mode": "single", "contentSelector": "article", "maxItems": 1}'::jsonb,
       (SELECT id FROM kb_knowledge WHERE kb_code = 'tech'), 1, 0, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM crawl_task WHERE task_name = 'Spring Boot 文档采集（web）');

-- ---------------------------------------------------------------------------
-- 4. 文档种子：7 条 status=0 的待处理文档
-- ---------------------------------------------------------------------------
-- 为什么预置：
--   采集模块是 Day 2 现场开发的，代码不在学生源码里；但索引管线（Day 3~4）
--   必须有原材料才跑得起来。这批数据代表"已经采进来的原始资料"，
--   而它要说明的只有一件事：**不管文件从哪来，落点都是这张表的一行、status=0**。
--   学生 Day 2 自己写的采集跑通后，产出的行与这里完全同构。
--
-- 为什么用 (kb_id, source_url) 判重：
--   与采集去重同一个键。种子也走这个键，脚本重复执行不会翻倍。
-- ---------------------------------------------------------------------------
INSERT INTO kb_document (kb_id, doc_name, doc_type, status, source_type, source_url, create_by, create_time)
SELECT k.id, v.doc_title, v.dtype, 0, 2, v.url, 1, NOW()
FROM (VALUES
    ('medical', '糖尿病饮食管理：碳水化合物计数法的临床应用', 'html',
     'https://europepmc.org/article/MED/38000001'),
    ('medical', '地中海饮食对 2 型糖尿病患者血糖控制的影响：随机对照试验', 'html',
     'https://europepmc.org/article/MED/38000002'),
    ('medical', '间歇性禁食在 2 型糖尿病管理中的证据：系统综述', 'html',
     'https://europepmc.org/article/MED/38000003'),
    ('medical', '膳食纤维摄入量与糖化血红蛋白的相关性：队列研究', 'html',
     'https://europepmc.org/article/MED/38000004'),
    ('medical', '低升糖指数饮食对糖尿病前期人群的干预效果', 'html',
     'https://europepmc.org/article/MED/38000005'),
    ('medical', '结构化营养教育模式在基层糖尿病管理中的比较研究', 'html',
     'https://europepmc.org/article/MED/38000006'),
    ('tech',    'Spring Boot 参考文档：Develop with Spring Boot', 'html',
     'https://docs.spring.io/spring-boot/reference/using/index.html')
) AS v(kb_code, doc_title, dtype, url)
JOIN kb_knowledge k ON k.kb_code = v.kb_code AND k.deleted = 0
WHERE NOT EXISTS (
    SELECT 1 FROM kb_document d
    WHERE d.kb_id = k.id AND d.source_url = v.url
);

-- ============================================================================
--  验证
--    \d crawl_task                              -- 应看到 run_status / last_message
--    select id, task_name, source_type, run_status, kb_id from crawl_task;
--    select id, kb_name, kb_code from kb_knowledge;
--    select kb_id, status, count(*) from kb_document group by 1,2;  -- 应为 medical 6 条 / tech 1 条，全 status=0
-- ============================================================================
