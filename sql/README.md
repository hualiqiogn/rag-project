# 数据库设计说明（RAG 智能知识库助手）

## 一、执行顺序

**全新环境一键建库（推荐）**：

```bash
docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 < sql/99_init_all_mysql.sql
docker exec -i rag-pgvector psql -U postgres < sql/99_init_all_pg.sql
```

> 99 号是下面各脚本的**静态快照**（按序拼接，MySQL / PG 两侧建库段均已幂等，可重复执行）。
> 改动了单个脚本后要重新拼接，别只改 99。

**分脚本执行（理解结构 / 存量库升级用）**，MySQL（端口 **3307**，容器内 3306）：

```bash
docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 < sql/00_create_databases.sql
docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 < sql/10_auth_schema.sql
docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 < sql/30_ai_schema.sql
docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 < sql/50_seed_auth.sql
docker exec -i rag-mysql mysql -uroot -p123456 --default-character-set=utf8mb4 < sql/51_seed_ai.sql
# 存量库按序号补跑 60 之后的全部增量（60 → 81；全新库 99 已包含）
```

> **增量脚本**（都可重入，`WHERE NOT EXISTS` / `IF NOT EXISTS`）：
> - `60_add_role_menu.sql`：角色管理升级为独立页面（2008 + 4 个按钮）
> - `61_add_menu_manage.sql`：菜单管理升级为独立页面（2009 + 3 个按钮）
> - `71_add_user_type.sql`：`sys_user` 增加 `user_type`（1 后台管理用户 / 2 前台注册用户）+ 3 条前台用户种子
> - `72_add_public_manage.sql`：新增 `sys_dict_type` / `sys_dict_item` / `sys_notice` 三张表；
>   菜单加「数据字典」（3010，挂后台管理下）+ 公告管理补 4 个按钮权限点；含字典种子与 2 条演示公告
> - `73_add_crawl_menu.sql`：采集管理补 3 个按钮权限点（`crawl:task:edit` / `crawl:task:remove` / `crawl:log:list`）+ ADMIN 授权
> - `74_cleanup_and_quota.sql`：删除阶段 0 遗留的 `rag_biz` 库（公告/字典已并入 auth）+ 新建 `ai_quota` 配额表并给存量用户初始化
> - `81_reorg_menu.sql`：**按功能域重组后台菜单树**（6 个后台目录：系统管理 / 模型管理 / 知识库 /
>   会话管理 / 数据采集 / 统计分析）；新增部门管理、日志管理、场景管理、分块管理、会话管理、
>   消息管理、数据抓取、模型/会话/场景统计、MCP 工具共 11 个页面菜单（MCP 工具菜单 id=3110，
>   perms=`mcp:tool:list`）；老目录 2000 停用；普通用户只保留前台。
>   **跑完必须重新登录**——菜单与权限点在登录时写进 JWT 快照
>
> 全新环境**推荐直接跑 99**；分脚本跑则 50 之后必须按序补跑以上增量——
> 菜单权限和字典/公告表都在增量里，50 号只保证"最小可登录"。

PostgreSQL + pgvector（端口 **5432**）：

```bash
docker exec -i rag-pgvector psql -U postgres < sql/40_ingest_schema_pg.sql
# 增量（存量库必跑；全新库也要跑，里面有知识库、采集任务与文档种子）
docker exec -i rag-pgvector psql -U postgres < sql/41_crawl_runtime_pg.sql
```

> `41_crawl_runtime_pg.sql` 做四件事：给 `crawl_task` 补 `run_status` / `last_message` 两列
> （增量 ALTER，因为 40 号是 DROP + CREATE 的全量重建脚本，改它会清库）、
> 插 2 个知识库种子（没有知识库，采集任务连落库目标都选不出来）、
> 插 mock / api / web 三条采集任务示例、
> 插 7 条 `status=0` 的文档种子（索引管线的原材料，采集代码 Day 2 现场写，先拿这批数据开工）。

> 也可以在 Navicat / DataGrip 里逐个打开执行，但注意 `40_ingest_schema_pg.sql`
> 里用了 psql 的 `\connect`，纯 GUI 客户端可能不认，建议用 `docker exec` 那条命令。

### ⚠️ Windows PowerShell 用户必看：中文变 `?` 的坑

上面 `docker exec -i ... < 文件` 的写法在 **Git Bash / Linux** 下没问题，但在
**PowerShell** 里，`<` 重定向不可用，如果改用管道 `Get-Content xx.sql | docker exec -i ...`，
PowerShell 会把文件内容按**系统 GBK 编码**发给容器，而 mysql 客户端按 utf8mb4 解析，
所有中文都会变成字面 `?`（`HEX()` 出来是 `3F`），且**不报任何错**。

PowerShell 下的正确做法是先 `docker cp` 进容器、在容器内部重定向：

```powershell
docker cp sql/00_create_databases.sql rag-mysql:/tmp/00.sql
docker exec rag-mysql sh -c "mysql -uroot -p123456 --default-character-set=utf8mb4 < /tmp/00.sql"
```

验证中文是否完好（`3F` = 已损坏的 `?`）：

```sql
select model_name, hex(left(model_name, 6)) from rag_ai.ai_model where model_code = 'qwen-plus';
-- 正确应为 E9809AE4B989...（"通义"的 UTF-8 字节），出现 3F3F3F 说明已损坏，
-- 只能 drop database 后用正确方式重新执行全部脚本
```

> 课堂价值：这是"字符集问题不报错、只静默写坏数据"的活案例，比 emoji 报 1366 那种
> 显式报错隐蔽得多——验收必须带 `HEX()` 检查。

## 二、库与服务的对应关系

一个服务一个库，不是"一个服务一张表"。这是微服务边界在数据层的体现：

| 库 | 实例 | 归属服务 | 内容 |
|----|------|---------|------|
| `rag_auth` | MySQL | rag-auth :8081 | 用户、角色、菜单、部门、字典、公告、日志 |
| `rag_ai` | MySQL | rag-ai :8083 | 大模型配置、提示词、会话、消息、反馈、MCP、配额 |
| `rag_ingest` | PostgreSQL | rag-ingest :8084 | 知识库、文档、分块（含向量）、采集 |

**网关和 mcp-server 不连任何库**：网关只做路由和验签，mcp-server 通过 HTTP 调别人。
（原 `rag_biz` 库已随 rag-biz 模块于 2026-11-02 移除，74 号脚本负责清理。）

两条必须守住的规矩：

1. **禁止跨库 join**。用户表在 `rag_auth`，会话表在 `rag_ai`，想拿"消息作者昵称"只能调接口或做冗余字段，不能写 `select ... from rag_ai.chat_message m left join rag_auth.sys_user u`。
2. **禁止跨库事务**。`@Transactional` 只管得住自己连的那个库，跨库要么用最终一致性（消息/补偿），要么就别拆。

## 三、表清单（共 24 张）

### rag_auth（11 张）

| 表 | 说明 | 关键点 |
|----|------|--------|
| `sys_dept` | 部门 | `ancestors` 存 `0,100,101` 路径，查子孙一条 like 搞定 |
| `sys_user` | 用户 | BCrypt 密文、登录失败计数、锁定时间、`user_type` 区分后台/前台 |
| `sys_role` | 角色 | `role_key` 稳定标识（ADMIN/USER），`data_scope` 数据范围 |
| `sys_user_role` | 用户角色 | 复合主键防重复授权 |
| `sys_menu` | 菜单 + 权限点 | M 目录 / C 菜单 / F 按钮，按钮也是记录 |
| `sys_role_menu` | 角色菜单 | 复合主键 |
| `sys_dict_type` | 字典类型 | 运营可改的枚举（`sys_` 前缀内置，物理删除，见 72 号） |
| `sys_dict_item` | 字典项 | 靠 `dict_type` 逻辑关联 |
| `sys_notice` | 公告 | 状态机 草稿→已发布→已下线，发布/下线独立接口 |
| `sys_login_log` | 登录日志 | 只增不改，故无 update/deleted |
| `sys_oper_log` | 操作日志 | 参数必须脱敏后入库 |

### rag_ai（10 张）

| 表 | 说明 | 关键点 |
|----|------|--------|
| `ai_model` | 大模型配置 | `api_key` 存 AES 密文；`is_default` 是"同类型内唯一" |
| `ai_prompt_template` | 提示词模板 | 改提示词不用改代码、不用重启 |
| `chat_session` | 会话 | 对外用 `session_id`(UUID)，防遍历越权 |
| `chat_message` | 消息 | `retrieved_chunks` JSON 存命中块ID，引用溯源的地基 |
| `chat_feedback` | 反馈 | 一人一条（唯一索引），差评是评测集来源 |
| `ai_quota` | 用量配额 | 每日上限 + 已用，Redis 做高频计数、这张表做账本（74 号新增） |
| `ai_call_log` | 模型调用明细 | 一次调用一行，`trace_id` 串起一次提问的全部调用（75 号新增） |
| `ai_model_scene` | 场景→模型映射 | 复合主键 `(scene, model_id)`；`sort` 即降级链顺序（77 号新增） |
| `mcp_tool` | MCP 工具注册 | `tool_desc` 是写给模型看的说明书 |
| `mcp_call_log` | 调用日志 | 排查"模型为什么没调工具"全靠它 |

### rag_ingest（5 张，PostgreSQL）

| 表 | 说明 | 关键点 |
|----|------|--------|
| `kb_knowledge` | 知识库 | 记住 embedding 模型与维度，换模型必须重建 |
| `kb_document` | 文档 | 状态机 0待处理→1处理中→2成功/3失败 |
| `kb_chunk` | 分块 + 向量 | `vector(1024)`，HNSW 索引 + trigram 索引 |
| `crawl_task` | 采集任务 | `crawl_config` 用 JSONB 存异构参数 |
| `crawl_log` | 采集日志 | 只增 |

## 四、全库字段约定

| 约定 | 规则 |
|------|------|
| 主键 | `id BIGINT AUTO_INCREMENT` / PG 用 `BIGSERIAL` |
| 审计字段 | `create_by` / `create_time` / `update_by` / `update_time` |
| 逻辑删除 | `deleted TINYINT`，0 未删 1 已删（MyBatis-Plus 全局配置指向它） |
| 状态 | `status TINYINT`，0 正常/启用，1 禁用/停用 |
| 排序 | `sort INT`，越小越靠前 |
| 时间 | `DATETIME`（不用 TIMESTAMP，避开 2038 问题） |
| 外键 | **一律不建物理外键**，只建索引 |
| 命名 | 表名单数、下划线；关联表 `主_从`（如 `sys_user_role`） |
| 字符集 | `utf8mb4` / `utf8mb4_general_ci` |

**日志表例外**：`sys_login_log`、`sys_oper_log`、`mcp_call_log`、`crawl_log` 不加
`deleted` / `update_time`——日志只增不改不删，加班字段等于告诉别人"可以改"。

**状态字段命名例外**：日志表的"成功/失败"用 `login_status` / `oper_status` /
`call_status` / `crawl_status`，不叫 `status`，避免和全局"0正常1禁用"的语义打架。

## 五、RBAC 五表怎么连

```text
sys_user ──< sys_user_role >── sys_role ──< sys_role_menu >── sys_menu
   │                                                              │
   └── dept_id ──> sys_dept                          perms 字段：ai:model:add
```

一次登录要跑三条查询，这也是"为什么登录接口要缓存权限"的原因：

```sql
-- 1. 查用户
select * from sys_user where username = ? and deleted = 0;
-- 2. 查角色
select r.* from sys_role r
  join sys_user_role ur on ur.role_id = r.id
 where ur.user_id = ? and r.status = 0 and r.deleted = 0;
-- 3. 查权限标识（按钮级）
select distinct m.perms from sys_menu m
  join sys_role_menu rm on rm.menu_id = m.id
  join sys_user_role ur on ur.role_id = rm.role_id
 where ur.user_id = ? and m.perms is not null and m.status = 0;
```

前两条的结果要放进 JWT（`userId`、`roles`），第三条一般放 Redis 或每次查——
权限点动辄几十个，全塞进 JWT 会让请求头膨胀到几 KB。

## 六、几个关键设计决策（上课可以直接讲）

**1. 为什么 `chat_message` 不存 chunk 全文，只存 ID 数组**

一条回答命中 5 个块，每块 500 字，就是 2500 字冗余，而且原文改了这里就成了脏数据。
存 ID 只占几十字节，前端点引用卡片时再按 ID 取原文，永远是新的。

**2. 为什么 `kb_chunk.embedding` 维度写死 1024**

`vector(1024)` 是列定义的一部分，改维度必须 `alter table` 重建列 + 重建索引 + 重算全量向量。
所以换 Embedding 模型不是"改个配置"，而是"新建知识库并重新灌数据"。这就是
`kb_knowledge` 要记 `embedding_model` 和 `dimension` 的原因——同一时刻库里可能有
两个知识库用不同模型，靠这两列区分。

**3. 为什么 `ai_model.is_default` 不能加唯一索引**

"默认对话模型"和"默认向量模型"要同时存在，所以唯一约束只能是"同类型内唯一"，
数据库的唯一索引表达不了（除非用 `(model_type, is_default) where is_default=1` 这种
部分索引，MySQL 不支持）。只能在 Service 层用事务保证：
先 `update ... set is_default=0 where model_type=?`，再置新的那条为 1。

**4. 为什么日志表不加逻辑删除**

删日志这事本身就不该存在。真要清理就按时间分区归档，而不是一行行标记删除。

**5. 为什么采集参数用 JSONB**

PubMed 要"关键词 + 年份 + 返回条数"，网页抓取要"CSS 选择器 + 翻页规则"，
字段完全不重合。拆成列会得到一堆永远为 NULL 的字段。
但要注意：**需要按它查询/排序的参数不能放 JSON**，那种情况老老实实加列 + 索引。

## 七、常见坑

| 坑 | 现象 | 原因 |
|----|------|------|
| 表名/字段名撞保留字 | 建表报 `1064 syntax error` | MySQL 8 里 `role`、`rank`、`groups`、`system` 都是保留字；`sys_role` 带 `sys_` 前缀所以没事，但**单独叫 `role` 不行** |
| 中文乱码 / emoji 报 1366 | 插入失败 | 库或表用了 `utf8`（3 字节），必须 `utf8mb4` |
| 时间差 8 小时 | `now()` 对不上 | 容器没设 `TZ=Asia/Shanghai`，或 JDBC 没带 `serverTimezone` |
| 逻辑删除后唯一索引冲突 | 删掉的用户名不能再用 | `uk_username` 不区分 `deleted`，解决：删除时把 username 改写为 `xxx_deleted_时间戳` |
| PG 报 `extension "vector" does not exist` | 建表失败 | 用了官方 `postgres` 镜像而不是 `pgvector/pgvector:pg16` |
| 向量检索报维度不匹配 | `different vector dimensions` | 写入的向量维度和 `vector(1024)` 不一致，检查 Embedding 模型 |

## 八、验证脚本

```sql
-- MySQL：确认 2 个库和 19 张表（rag_auth 11 + rag_ai 8）
show databases like 'rag%';
select table_schema, count(*) from information_schema.tables
 where table_schema in ('rag_auth','rag_ai') group by table_schema;

-- 确认账号与角色
select u.id, u.username, u.status, r.role_name
  from rag_auth.sys_user u
  join rag_auth.sys_user_role ur on ur.user_id = u.id
  join rag_auth.sys_role r on r.id = ur.role_id;

-- 确认 ADMIN 的菜单数与 USER 的菜单数（应为全部 / 2）
select role_id, count(*) from rag_auth.sys_role_menu group by role_id;
```

```sql
-- PostgreSQL：确认 5 张表和向量索引
\dt
\d kb_chunk
select extname from pg_extension where extname in ('vector','pg_trgm');
```

## 九、模型配置指引（跑通问答前必做）

种子里的 6 个模型 `api_key` 全部为 NULL，路由层会过滤没配 Key 的模型——
不配置，提问会得到「没有可用的模型，请先到大模型管理里配置」。按以下三步走：

### 9.1 生成并配置 AES 加密密钥（Nacos）

模型 Key 在库里是 AES-GCM 密文，加密密钥从 Nacos 注入，不写在代码里：

```bash
# 生成一个 32 字节 Base64 密钥（每环境唯一，泄露 = 库里全部密文可解）
openssl rand -base64 32
```

写入 Nacos 的 `rag-ai-dev.yml`（改完重启 rag-ai 生效）：

```yaml
rag:
  crypto:
    aes-key: "上面生成的 Base64 字符串"
```

### 9.2 给模型填 Key（管理页：模型管理 → 编辑）

| 模型 | 场景 | 必配 | Key 来源 |
|---|---|---|---|
| qwen-plus（id=1） | chat 主力 / rewrite | **必配** | 阿里云百炼控制台 API-KEY |
| qwen-max（id=2） | chat 备用 / audit | 建议 | 同上（同一个 Key 可共用） |
| text-embedding-v4（id=4） | embedding | **必配，否则检索全挂** | 同上 |
| gte-rerank（id=6） | rerank | 精排要启用时 | 同上 |
| qwen3:8b / bge-m3（ollama） | 本地兜底 | 不需要 Key | 需本地 Ollama，默认停用 |

### 9.3 换用 DeepSeek（可选）

当前实际对话走 DeepSeek 时，新增一条模型记录：provider 填 `deepseek`（工厂按
OpenAI 兼容协议处理），base-url `https://api.deepseek.com`，model_code
`deepseek-chat`，然后在场景管理把 chat / rewrite 绑到它。百炼的模型可以留作降级链的第二位。
