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

-- 幂等建库：已存在则跳过（psql 的 \gexec 会把上面 SELECT 拼出的语句当作新语句执行）
-- 这样重复执行本脚本不会报 "database already exists" 而中断后面的建表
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
