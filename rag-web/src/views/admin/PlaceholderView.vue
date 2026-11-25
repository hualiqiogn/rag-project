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
