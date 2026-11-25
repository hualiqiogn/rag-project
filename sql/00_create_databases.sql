-- ============================================================================
--  Rag 智能知识库助手 —— 00 建库脚本（MySQL 8.0）
--  连接方式：mysql -h 127.0.0.1 -P 3307 -uroot -p123456
--  执行顺序：00 → 10 → 30 →（PG）40 → 50
--
--  【为什么分库不建一个大库】
--  微服务的边界应该体现在数据库上。一个服务一个库，物理上就不可能写出
--  "join 别人的表"这种代码，边界才守得住。网关不连库、mcp-server 不连库，
--  所以 MySQL 这里只有 2 个业务库（PG 的 rag_ingest 由 40 号脚本负责）。
--
--  【库与服务的对应关系】
--    rag_auth  → rag-auth  :8081  登录注册、RBAC、字典、公告
--    rag_ai    → rag-ai    :8083  大模型管理、会话、反馈、MCP、配额
--    (PG) rag_ingest → rag-ingest :8084  知识库、分块、向量、采集
-- ============================================================================

CREATE DATABASE IF NOT EXISTS `rag_auth`
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

CREATE DATABASE IF NOT EXISTS `rag_ai`
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

-- 说明：字符集必须是 utf8mb4。utf8 在 MySQL 里是"残缺版"（最多 3 字节），
-- 存不了 emoji 和部分生僻字，学生填个昵称带 emoji 就会报 1366 错误。
