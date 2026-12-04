# RAG 项目部署上线清单

本文按「中间件 → 配置 → 服务 → Key → 验证」的顺序，记录一套可复现的上线流程，
并把本地实战踩过的坑写进对应步骤。教学 / 演示环境可直接照做；生产环境务必先做文末安全加固。

## 一、启动中间件

```bash
docker compose up -d
```

一键起 5 个容器：Nacos 3.0.3（8848 / 控制台 18080）、MySQL 8（3307）、
PostgreSQL 16 + pgvector（5432）、Redis 7（6379）、MinIO（9000 / 控制台 9001）。

> **坑 1：WSL 代理导致 Docker 引擎起不来。**
> 若 `docker ps` 报 `Docker Desktop is unable to start` / `localhost 代理配置未镜像到 WSL`，
> 说明本机的 `HTTP_PROXY/HTTPS_PROXY` 指向了 localhost，WSL 的 NAT 模式不支持。
> 处理：关闭系统里指向 localhost 的代理，或在 Docker Desktop 设置里关闭代理复用后
> `docker desktop restart`。判断引擎是否真的好了，用 `docker desktop status` 看是否为 `running`，
> 而不是只看 `netstat`——端口转发残留时 netstat 仍显示 LISTENING，但后端容器已不可达。

确认引擎和容器都健康：

```bash
docker desktop status                 # Status: running
docker ps                             # 5 个容器均 Up
docker exec rag-mysql mysql -uroot -p123456 -e "select 1"
```

## 二、初始化数据库

```bash
docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 < sql/99_init_all_mysql.sql
docker exec -i rag-pgvector psql -U postgres < sql/99_init_all_pg.sql
```

99 号脚本是全量快照；存量库升级按 `sql/README.md` 的顺序跑增量脚本。
**改了任何增量脚本，必须重新拼接 99**，否则新环境拿到的还是旧结构。

## 三、导入 Nacos 配置

在 `DEFAULT_GROUP` 下导入 `rag-common-dev.yml`、`rag-datasource-dev.yml`、`rag-gateway-dev.yml`、
`rag-auth-dev.yml`、`rag-ai-dev.yml`、`rag-ingest-dev.yml`、`rag-mcp-server-dev.yml`
（仓库 `.workbuddy/nacos-backup/` 有备份，该目录已 gitignore）。

两个必须一致的点：

- `rag-gateway-dev.yml` 的 `rag.security.whitelist` 必须含 `/api/auth/refresh`，否则 access token 过期后
  access token 无法静默续期，用户被直接踢回登录页。
- `rag.internal.key`（mcp-server）与 `rag.internal.key`（rag-ai）必须相同，否则 MCP 调内部检索接口 401。

> **坑 2：中文配置解析失败。**
> 本地用 `mvn spring-boot:run` 或 java -jar 启动时，必须给 JVM 加 `-Dfile.encoding=UTF-8`，
> 否则 Nacos 里的中文注释可能触发 YAML 解析失败。

## 四、启动后端服务

按依赖顺序：`gateway` → `auth` / `ai` / `ingest` / `mcp-server`。

```bash
mvn clean install -DskipTests
java -Dfile.encoding=UTF-8 -jar rag-gateway/target/rag-gateway-1.0.0.jar
java -Dfile.encoding=UTF-8 -jar rag-auth/target/rag-auth-1.0.0.jar
java -Dfile.encoding=UTF-8 -jar rag-ai/target/rag-ai-1.0.0.jar
java -Dfile.encoding=UTF-8 -jar rag-ingest/target/rag-ingest-1.0.0.jar
java -Dfile.encoding=UTF-8 -jar rag-mcp-server/target/rag-mcp-server-1.0.0.jar
```

> **坑 3：8083 被占用。**
> 本机 8083 可能被 QQ 等程序占用。若不能释放，可用命令行参数临时改端口，
> 不改任何项目文件：`java -jar rag-ai-1.0.0.jar --server.port=8086`，
> 同时给 mcp-server 加 `--rag.ai.base-url=http://localhost:8086`。
> 网关路由走 `lb://rag-ai` 服务发现，会自动发现新端口，前端不受影响。

## 五、配置大模型 Key（关键）

**当前代码不读 `DEEPSEEK_API_KEY` / `BAILIAN_API_KEY` 环境变量。**
Key 必须以明文填进管理页，由后端 AES-GCM 加密后写入 `ai_model.api_key`；列表只显示掩码。

1. 前端 `npm run dev`，打开 `http://localhost:5173`，用 ADMIN 账号登录（种子见 `sql/50_seed_auth.sql`）。
2. 进入「大模型管理 → 模型管理」，编辑：
   - `deepseek-chat`（chat / rewrite / audit 共用）→ 填 DeepSeek Key；
   - `text-embedding-v4`（向量化必需）→ 填百炼 Key；
   - `gte-rerank`（可选，开精排才用）→ 填百炼 Key。
3. 编辑弹窗的 Key 框**留空表示不修改原 Key**，直接粘贴明文保存即可。
4. 点每行的「连通性测试」验证：chat 返回「连通成功」，embedding 返回维度 1024。

> **坑 4：AES 密钥必须全环境一致。**
> `ai_model.api_key` 是用 `rag.crypto.aes-key` 加密的。该值一旦变更，所有已存 Key 都解不开，
> 会报「API Key 解密失败，请到模型管理页重新录入」。上线时用强随机值覆盖 `RAG_AES_KEY`，
> 并确保 Nacos `rag-ai-dev.yml` 与之一致；设好后不要再改。

## 六、端到端验证

```bash
# 登录拿 token
curl -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"naruto","password":"123456"}'

# 建会话
curl -X POST http://localhost:8080/api/ai/sessions -H "Authorization: Bearer $TOKEN"

# 提问（替换为上一步的 sessionId）
curl -X POST http://localhost:8080/api/ai/chat \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"sessionId":"<sessionId>","question":"Spring Boot 有哪些核心特性？"}'
```

一次成功的问答应满足：

- 响应 `code=200`，答案带 `[1][2]` 编号引用，`references` 非空；
- `chat_message` 表新增 user / assistant 两条，`audit_status` 不为 null；
- `ai_call_log` 新增 `rewrite → embedding → chat → audit → chat` 等调用，
  同一次提问的 `trace_id` 相同（这是全链路串联的证据）。

## 七、生产安全加固

仓库里所有账号密码、JWT 密钥、AES 密钥、内部调用密钥都是**本地演示默认值**，
开源展示没问题，真实上线必须：

1. 替换 MySQL / Redis / MinIO 密码，限制端口暴露范围（不要 `0.0.0.0` 全开）；
2. 用强随机值覆盖 `jwt.secret`、`RAG_AES_KEY`、`RAG_INTERNAL_KEY`；
3. 删除 Nacos `rag-ai-dev.yml` 里模型 Key 的明文兜底值，改为纯 `${DEEPSEEK_API_KEY}` /
   `${BAILIAN_API_KEY}` 无兜底（Key 只在管理页录入，服务端加密存储）；
4. 核对网关白名单只放登录、注册、刷新等必要路径；
5. 管理接口已在服务端校验 ADMIN 角色（前端路由权限只管菜单显隐，不作为安全边界）；
6. 若这些 Key 曾明文出现在配置或聊天记录里，**上线前到平台轮换**，旧 Key 作废。
