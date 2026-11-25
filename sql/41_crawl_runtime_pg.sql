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
