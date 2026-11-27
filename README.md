# RAG 智能知识库助手

一套可运行、可演示的 RAG（检索增强生成）全栈项目：从文档上传、解析分块、向量化入库，
到多轮问答、意图分流、检索增强、答案审核与引用回填，再通过 MCP 把知识检索能力开放给外部 Agent。

项目按微服务拆分，后端 7 个 Maven 模块 + 1 个 Vue3 前端，MySQL 21 张表 + PostgreSQL/pgvector 5 张表。
定位是**教学 / 求职演示项目**：链路完整、注释详尽，但默认凭据均为 demo 值，上线前必须替换（见文末安全须知）。

---

## 一、功能域

| 功能域 | 主要内容 |
|---|---|
| 认证与权限 | JWT 双 Token（access + refresh）、RBAC、部门/菜单/字典/公告、登录与操作日志 |
| 知识库与文档 | 知识库 CRUD、MinIO 上传、MD5 秒传、文档状态机、失败重试 |
| 离线索引管线 | 下载 → Tika 解析 → 清洗 → 递归分块 → 分批向量化 → 同事务落库（六态状态机 + 条件更新抢占） |
| 会话与消息 | 会话 UUID、归属校验、多轮上下文、自动标题、消息明细与反馈 |
| 问答增强 | 意图分流（规则优先）、问题改写、查询拆解 + 多路召回 + RRF + 三级降级 + rerank、答案审核、SSE 流式输出 |
| 模型治理 | 模型 CRUD、AES 密钥加密、三协议工厂、场景绑定、路由与降级链、调用记账与配额 |
| 统计与开放 | 统计大屏、模型/会话/场景专项统计、无答案 TOP20、MCP 工具管理与调用日志 |

## 二、技术栈

- 后端：Spring Boot 3.5、Spring Cloud 2025、Spring AI、Spring Cloud Gateway、OpenFeign、Sentinel、MyBatis-Plus
- 存储：MySQL 8、PostgreSQL 16 + pgvector、Redis 7、MinIO
- 前端：Vue 3、Vite、Element Plus、Pinia、Vue Router
- 开放协议：MCP（WebMVC SSE，`@Tool` 自动注册）

## 三、模块与端口

| 模块 | 端口 | 数据库 | 职责 |
|---|---:|---|---|
| `rag-gateway` | 8080 | 无 | 统一入口、JWT 验签、身份头注入、Sentinel 限流 |
| `rag-auth` | 8081 | MySQL `rag_auth` | 登录注册、RBAC、菜单权限、日志 |
| `rag-ai` | 8083 | MySQL `rag_ai` | 会话问答、检索生成、模型治理、统计、MCP 记账 |
| `rag-ingest` | 8084 | PG `rag_ingest` | 知识库、文档、索引管线、采集任务 |
| `rag-mcp-server` | 8085 | 无 | MCP 工具暴露，通过 OpenFeign 调 `rag-ai` 内部检索接口 |
| `rag-web` | 5173 | 无 | 前端页面（Vite 代理 `/api` → 网关 8080） |

`rag-common`（通用能力）、`rag-api`（共享 DTO / VO）为库模块，不单独启动。

## 四、快速开始

### 1. 启动中间件

```bash
docker compose up -d
```

包含 Nacos 3.0.3（8848，控制台 18080）、MySQL 8（3307）、PostgreSQL + pgvector（5432）、Redis（6379）。
MinIO 需自行启动，并按 Nacos `rag-ingest-dev.yml` 的 `rag.minio.*` 配置地址与桶。

### 2. 初始化数据库

```bash
docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 < sql/99_init_all_mysql.sql
docker exec -i rag-pgvector psql -U postgres < sql/99_init_all_pg.sql
```

99 号脚本是各增量脚本的静态快照，全新库直接跑它即可；存量库升级见 `sql/README.md`。
**改了增量脚本必须重新拼接 99**，否则新环境拿到的还是旧结构。

### 3. Nacos 配置

在 `DEFAULT_GROUP` 下准备以下配置（对应各模块 `application.yml` 的 `config.import`）：

- `rag-common-dev.yml`：`jwt.secret`（≥32 字节）、`jwt.expire-millis`、`jwt.refresh-expire-millis`
- `rag-datasource-dev.yml`：MySQL / PG 连接串、MyBatis-Plus 配置
- `rag-gateway-dev.yml`：路由与 `rag.security.whitelist`
- `rag-auth-dev.yml`、`rag-ai-dev.yml`、`rag-ingest-dev.yml`、`rag-mcp-server-dev.yml`

> **JWT 续期依赖白名单**：若 `rag-gateway-dev.yml` 显式配置了 `rag.security.whitelist`，
> 务必把 `/api/auth/refresh` 加进去，否则 access token 过期后无法静默续期，会被直接踢回登录页。
> 未配置时使用代码内默认值，已包含该路径。

模型密钥按环境变量注入，避免写进仓库：

```bash
export RAG_AES_KEY='<32 字节以上 Base64 密钥>'   # AI 侧模型 API Key 加密密钥
export RAG_INTERNAL_KEY='<内部服务调用密钥>'      # rag-ai 与 rag-mcp-server 必须一致
```

大模型 API Key（DeepSeek / DashScope）在 Nacos 的 `rag-ai-dev.yml` 或管理页配置。

### 4. 启动服务

按依赖顺序启动：`gateway` → `auth` / `ai` / `ingest` / `mcp-server`（网关路由走 Nacos 服务发现，需等实例注册）。

```bash
mvn clean install -DskipTests
# 分别启动各 Application；命令行启动时给 JVM 加 -Dfile.encoding=UTF-8，
# 否则 Nacos 中的中文注释可能触发 YAML 解析失败
```

前端：

```bash
cd rag-web
npm install
npm run dev
```

打开 `http://localhost:5173`，种子账号见 `sql/50_seed_auth.sql`（ADMIN 与前台 USER 各一个）。

### 5. 自检

```bash
mvn compile                 # 后端全模块编译
cd rag-web && npm run build  # 前端构建
```

## 五、两条核心链路

**离线索引**：上传校验 → MD5 秒传 → MinIO + `kb_document(status=0)` → Tika 解析 → 清洗分块 →
分批向量化（≤10 条/批）→ `kb_chunk` 落库 / 失败态。六态状态机 + 条件更新抢占，不用分布式锁。

**在线问答**：会话校验 → 意图分流 → 问题改写（有多轮和指代词才触发）→ 向量化 →
查询拆解 + 多路召回 + RRF 融合 + 三级降级 + rerank → 拼 Prompt `[1][2]` → 生成（SSE）→
L1/L2 审核 → 引用回填 + 消息落库。检索用改写句、生成用原句；每次模型调用写 `ai_call_log`，
`trace_id` 串联。

**MCP 开放**：外部 Agent 从 `/sse` 建连，`tools/list` 看到 `kb_retrieve`，调用后经 OpenFeign
（`X-Internal-Key`）请求 `rag-ai` 的 `/ai/internal/retrieve`，并在 `mcp_call_log` 记账。
管理页「模型管理 → MCP 工具」可查看工具清单与调用日志。

## 六、目录结构

```
sql/                 建库 + 种子 + 增量菜单脚本（99 为全量快照）
rag-common/          统一响应、异常、JWT、脱敏等
rag-api/             服务间共享 DTO / VO
rag-gateway/         网关、白名单、Sentinel 限流、身份头注入
rag-auth/            认证授权、用户/角色/菜单/部门/字典/公告/日志
rag-ai/              会话、意图、改写、检索、生成、模型、统计、内部接口
rag-ingest/          知识库、文档、五步索引管线、采集任务
rag-mcp-server/      MCP 工具注册与 OpenFeign 客户端
rag-web/             Vue3 前端（前台对话 + 后台管理）
```

## 七、安全须知

仓库内所有账号密码、JWT 密钥、AES 密钥、内部调用密钥都是**本地演示默认值**
（`docker-compose.yml`、`application.yml` 及各 Nacos 配置的默认值）。开源展示没问题，
真实部署请务必：

1. 替换数据库 / Redis / MinIO 密码，限制端口暴露范围；
2. 用强随机值覆盖 `jwt.secret`、`RAG_AES_KEY`、`RAG_INTERNAL_KEY`；
3. 核对网关白名单只放登录、注册、刷新等必要路径；
4. 管理接口已在服务端校验 ADMIN 角色（前端路由权限只管菜单显隐，不作为安全边界）；
5. 模型 API Key 只放服务端配置，不要提交到 Git。

## 八、许可

MIT License，详见 `LICENSE`。
