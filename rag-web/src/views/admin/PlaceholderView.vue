<template>
  <div class="page">
    <el-card shadow="never">
      <div class="header">
        <div>
          <h3 class="title">{{ $route.meta.title }}</h3>
          <p class="desc">{{ stageHint }}</p>
        </div>
        <el-tag type="warning" effect="plain">待实现</el-tag>
      </div>

      <el-divider />

      <p class="block-title">本页在课程中的交付内容</p>
      <ul class="todo">
        <li v-for="(item, i) in todos" :key="i">{{ item }}</li>
      </ul>

      <el-alert type="info" :closable="false" show-icon class="tip"
                title="菜单、路由、权限、布局均已就绪"
                description="本页当前是骨架：侧边栏能进来、路由能命中、权限能拦截，只有业务表格/表单随对应阶段填充。这正是真实项目的推进节奏——先跑通骨架，再填业务。" />
    </el-card>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'

const route = useRoute()

// 每个占位页写明它属于哪个阶段，避免"点进来一片空白还不知道为什么"
const STAGE_MAP = {
  '大模型管理': {
    stage: '阶段 5：模型 CRUD、API Key 加密存储、参数模板、对话测试台、默认模型切换',
    todos: [
      '模型列表：名称 / 厂商 / modelCode / 类型（对话/向量/重排）/ 是否默认',
      '新增模型：API Key 用 AES 加密入库，列表只显示掩码 sk-****abcd',
      '参数模板：temperature / maxTokens / topP，按模型保存可复用',
      '对话测试台：选模型 → 输入问题 → 立即返回，验证 Key 是否可用',
      '默认模型切换：同类型内唯一，用事务保证（update 全部为 0 再置 1）'
    ]
  },
  '知识库管理': {
    stage: '阶段 3：文档上传、解析、分块、向量化入库与状态机',
    todos: [
      '知识库 CRUD：名称 / 编码 / embedding 模型 / 维度 / 分块参数',
      '文档上传：PDF / Word / Markdown，Tika 解析后按 chunk-size 分块',
      '入库状态机：待处理 → 处理中 → 成功 / 失败（失败可重试）',
      '分块预览：点击文档查看它的 chunk 列表与向量维度',
      '重建索引：换 embedding 模型时必须整库重灌（维度写死在列定义里）'
    ]
  },
  '采集管理': {
    stage: 'Day 2：文档的两个入口之一——采集任务 CRUD、执行引擎、去重限速、采集日志',
    todos: [
      '任务列表：来源类型（API / 网页）、关键词、启用状态、上次执行结果',
      '任务配置：crawl_config 用 JSONB 存异构参数（API 用关键词+年份，网页用 CSS 选择器）',
      '立即执行 / 定时执行：异步跑，接口不能阻塞；同一任务不能并发双跑',
      '去重：键是 (kb_id, source_url)，不是标题——标题会改，URL 才是外部内容的唯一标识',
      '礼貌爬取：User-Agent、请求间隔、失败退避重试、内网地址拦截',
      '采集落库：结果写 kb_document，status=0，与上传走同一个消费端'
    ]
  },
  '公告管理': {
    stage: '阶段 2：公告 CRUD、发布/撤回、置顶、按角色可见',
    todos: [
      '公告列表：标题、状态（草稿/已发布/已撤回）、置顶、可见角色',
      '富文本编辑与预览',
      '发布 / 撤回：状态机流转，撤回后前台不再展示',
      '按角色可见：target_roles 存角色 ID 列表，前台查询时过滤'
    ]
  },
  '系统管理': {
    stage: '阶段 9：角色 / 菜单 / 字典 / 操作日志',
    todos: [
      '角色管理：roleKey 稳定标识、dataScope 数据范围、菜单授权树',
      '菜单管理：M/C/F 三种类型，F 按钮也是记录（最容易找错地方）',
      '字典管理：运营可改的枚举，避免写死在代码里',
      '操作日志：AOP 切面统一记录，参数必须脱敏后入库'
    ]
  },

  // ===== 以下为「按功能域重组菜单」后新增的页面（sql/81_reorg_menu.sql）=====
  // 规矩：占位页必须写清"现状"和"还差什么"，否则过两周自己也说不清
  // 这个页面是没做，还是做了但没接。
  '部门管理': {
    stage: '现状：sys_dept 表与后端接口已在 rag-auth，页面待补',
    todos: [
      '部门树：parent_id 自关联，支持无限层级折叠（后端已按树返回）',
      '部门字段：部门名称 / 负责人 / 联系电话 / 排序 / 状态（停用不影响历史数据）',
      '停用前置校验：部门下还有在用用户时不允许停用，避免出现"孤儿用户"',
      '用户归属：用户管理页的部门下拉直接复用这棵树'
    ]
  },
  '日志管理': {
    stage: '现状：sys_login_log / sys_oper_log 两张表已建，写入侧待补，页面待补',
    todos: [
      '登录日志：登录/登出/失败原因（密码错、账号锁定、验证码错），带 IP 与 UA',
      '操作日志：AOP 切面统一埋点，记录模块、方法、参数、耗时、结果',
      '参数脱敏：密码、Token、API Key 一律不入库，这是日志表的红线',
      '查询条件：时间范围 + 操作人 + 模块 + 结果（按时间倒序，走 idx_create_time）',
      '清理策略：按保留天数归档或删除，日志表长得最快'
    ]
  },
  '场景管理': {
    stage: '现状：功能已可用——在「大模型管理」页的第二个 tab 里配置；本页为独立入口占位',
    todos: [
      '场景 → 模型的绑定关系（ai_model_scene），同一场景可绑多个模型',
      '优先级排序 = 降级链：主模型失败/超时按顺序换下一个，顺序错了等于没配置',
      '场景清单：CHAT（问答生成）/ EMBEDDING（向量化）/ RERANK（精排）/ AUDIT（答案审核）/ INTENT（意图识别）/ REWRITE（问题改写）',
      '拆成独立页的原因：模型管理是"有哪些模型"，场景管理是"哪个环节用哪个模型"，两件事的变更频率不同',
      '拆分后大模型管理页只保留模型 CRUD 与连通性测试，tab 去掉'
    ]
  },
  '分块管理': {
    stage: '现状：kb_chunk 表与入库管线已通，查看页面待补',
    todos: [
      '分块列表：按文档过滤，显示序号、内容预览、字符数、是否命中向量索引',
      '分块详情：完整正文 + 向量维度 + 来源页码（引用回溯的最后一公里）',
      '检索自测：输入一句话，看这个库里 topK 命中哪些块、相似度多少',
      '重建索引：换 embedding 模型必须整库重灌（维度写死在列定义里，改模型等于换表）',
      '注意：分块是管线产物，不提供手工编辑——手改分块会和文档原文不一致'
    ]
  },
  '会话管理': {
    stage: '现状：chat_session 表与前台会话接口已通，管理端跨用户视角待补',
    todos: [
      '会话列表：用户、标题（首轮自动生成）、消息数、创建/最后活跃时间',
      '过滤条件：按用户、时间范围、是否有反馈（点踩的会话优先看）',
      '归属校验：管理端能看全部，普通用户只能看自己的（where 里带 user_id）',
      '删除策略：逻辑删除，消息级联隐藏但保留 ai_call_log 的记账'
    ]
  },
  '消息管理': {
    stage: '现状：chat_message 已存意图/改写句/引用/token/审核状态，明细页待补',
    todos: [
      '消息明细：用户问 / 改写后的问题 / 意图 / 答案 / 引用块 / token 用量 / 耗时',
      '审核状态可视化：0 未审核、1 通过、2 打回重写、3 重写后仍异常',
      '反馈关联：这条回答被点赞还是点踩、点踩原因（chat_feedback）',
      '排查入口：从一条差评消息跳到对应的 ai_call_log（trace_id 串联）'
    ]
  },
  '数据抓取': {
    stage: '现状：采集器已在 rag-ingest（8084），抓取结果视图待补',
    todos: [
      '抓取结果列表：来源 URL、标题、抓取时间、去重状态、入库状态',
      '去重依据：(kb_id, source_url) 复合唯一——标题会改，URL 才是外部内容的唯一标识',
      '入队与落库：抓到的内容写 kb_document（status=0），与上传共用同一条消费链',
      '失败重试：网络错误退避重试，内容为空/解析失败直接标失败并记原因',
      '礼貌抓取：UA 声明、请求间隔、内网地址拦截（SSRF 防护）'
    ]
  },
  '模型统计': {
    stage: '现状：ai_call_log 记账完整，专项页面待补（大屏已有 TOP5 模型）',
    todos: [
      '按模型维度：调用次数、成功/失败率、平均耗时、P95 耗时、token 总量',
      '按时间对比：环比昨/上周，识别"哪个模型突然变慢"',
      '成本估算：token 数 × 单价（单价配在 ai_model 上，随厂商调价维护）',
      '失败下钻：按错误类型分组（超时 / 限流 / 鉴权 / 内容审核拒绝）',
      '口径说明：全部来自 ai_call_log，不额外建统计中间表'
    ]
  },
  '会话统计': {
    stage: '现状：chat_message / chat_session 已有数据，统计接口待补（大屏已有提问数）',
    todos: [
      '核心指标：会话数、提问数、平均轮次、活跃用户数（按日/周/月）',
      '意图分布：kb_qa / chitchat / oos / clarify 四类的占比',
      '质量指标：点踩率、审核打回率、无答案率（命中为空的比例）',
      '留存视角：只问一次的会话占比——高说明首答没解决问题',
      '口径说明：提问数从 chat_message 取，不重复计系统消息'
    ]
  },
  '场景统计': {
    stage: '现状：ai_call_log.scene 已记录，专项页面待补（大屏已有场景占比饼图）',
    todos: [
      '场景维度：CHAT / INTENT / REWRITE / EMBEDDING / RERANK / AUDIT 的调用量占比',
      '成本结构：意图分流前置省下的调用量要能在这里看见（省了多少次 CHAT）',
      '耗时拆解：一次问答的总耗时 = 各场景耗时之和，瓶颈一眼可见',
      '降级可见：RERANK 失败率高的时间段，检索会退回粗排，答案质量随之下降'
    ]
  }
}

const current = computed(() => STAGE_MAP[route.meta.title] || { stage: '对应教学阶段待实现', todos: [] })
const stageHint = computed(() => current.value.stage)
const todos = computed(() => current.value.todos)
</script>

<style scoped>
.page {
  max-width: 980px;
}

.header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
}

.title {
  margin: 0 0 6px;
  color: #1f2d3d;
}

.desc {
  margin: 0;
  color: #909399;
  font-size: 13px;
}

.block-title {
  font-weight: 600;
  color: #303133;
  margin: 0 0 10px;
}

.todo {
  margin: 0 0 18px;
  padding-left: 20px;
  color: #606266;
  line-height: 2;
  font-size: 14px;
}

.tip {
  margin-top: 8px;
}
</style>
