<template>
  <div class="page">
    <!--
      管理端消息明细：意图分流 / 问题改写 / L1L2 审核 / 用户反馈四类信息的复盘入口。
      支持从会话管理页跳转进来（URL 带 sessionId 自动过滤）。
    -->
    <el-card shadow="never" class="toolbar">
      <div class="toolbar-row">
        <div class="filters">
          <el-input v-model="query.sessionId" placeholder="会话 ID（精确）" clearable style="width: 300px"
                    @keyup.enter="fetchList" @clear="fetchList" />
          <el-input v-model="query.userId" placeholder="用户 ID" clearable style="width: 130px"
                    @keyup.enter="fetchList" @clear="fetchList" />
          <el-select v-model="query.msgRole" placeholder="角色" clearable style="width: 120px"
                     @change="fetchList">
            <el-option label="用户" value="user" />
            <el-option label="助手" value="assistant" />
          </el-select>
          <el-select v-model="query.intent" placeholder="意图" clearable style="width: 130px"
                     @change="fetchList">
            <el-option v-for="(text, code) in INTENT_TEXT" :key="code" :label="text" :value="code" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="fetchList">查询</el-button>
          <el-button v-if="query.sessionId" :icon="Back" @click="clearSession">清会话</el-button>
        </div>
      </div>
    </el-card>

    <el-card shadow="never" class="table-card">
      <el-table v-loading="loading" :data="rows" stripe border>
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="sessionId" label="会话 ID" width="120" show-overflow-tooltip>
          <template #default="{ row }">
            <span :title="row.sessionId">{{ shortSession(row.sessionId) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="userId" label="用户" width="80" align="center" />
        <el-table-column label="角色" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.msgRole === 'user' ? 'primary' : 'success'" size="small" effect="plain">
              {{ row.msgRole === 'user' ? '用户' : '助手' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="content" label="内容" min-width="220" show-overflow-tooltip />
        <el-table-column label="意图" width="100" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.intent" size="small" effect="plain">{{ intentText(row.intent) }}</el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="改写" width="70" align="center">
          <template #default="{ row }">
            <el-tooltip v-if="row.rewrittenQuery" :content="row.rewrittenQuery" placement="top">
              <el-tag type="warning" size="small" effect="plain">已改写</el-tag>
            </el-tooltip>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="审核" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="AUDIT_TYPE[row.auditStatus] ?? 'info'" size="small">
              {{ AUDIT_TEXT[row.auditStatus] ?? row.auditStatus }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="反馈" width="90" align="center">
          <template #default="{ row }">
            <el-tooltip v-if="row.feedbackReasons" :content="'踩原因：' + row.feedbackReasons" placement="top">
              <span class="feedback">👍{{ row.likeCount }} 👎{{ row.dislikeCount }}</span>
            </el-tooltip>
            <span v-else-if="row.likeCount > 0 || row.dislikeCount > 0" class="feedback">
              👍{{ row.likeCount }} 👎{{ row.dislikeCount }}
            </span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="Token" width="90" align="center">
          <template #default="{ row }">{{ row.totalTokens == null ? '-' : row.totalTokens }}</template>
        </el-table-column>
        <el-table-column label="耗时" width="90" align="center">
          <template #default="{ row }">{{ row.costTime == null ? '-' : row.costTime + 'ms' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="STATUS_TYPE[row.msgStatus] ?? 'info'" size="small">
              {{ STATUS_TEXT[row.msgStatus] ?? row.msgStatus }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="时间" width="170" />
        <el-table-column label="详情" width="80" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="showDetail(row)">查看</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-model:current-page="query.pageNum" v-model:page-size="query.pageSize"
                     :total="total" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50]"
                     class="pager" @current-change="fetchList" @size-change="fetchList" />
    </el-card>

    <!-- 消息详情抽屉：正文 + 改写句 + 审核意见 + 反馈原因 -->
    <el-drawer v-model="detail.visible" title="消息详情" size="520px">
      <el-descriptions :column="1" border>
        <el-descriptions-item label="消息 ID">{{ detail.row?.id }}</el-descriptions-item>
        <el-descriptions-item label="会话 ID">{{ detail.row?.sessionId }}</el-descriptions-item>
        <el-descriptions-item label="角色">{{ detail.row?.msgRole === 'user' ? '用户' : '助手' }}</el-descriptions-item>
        <el-descriptions-item v-if="detail.row?.modelCode" label="模型">{{ detail.row.modelCode }}</el-descriptions-item>
        <el-descriptions-item label="正文">
          <pre class="content">{{ detail.row?.content }}</pre>
        </el-descriptions-item>
        <el-descriptions-item label="改写后检索问题">
          {{ detail.row?.rewrittenQuery || '（未改写）' }}
        </el-descriptions-item>
        <el-descriptions-item label="审核状态">
          {{ AUDIT_TEXT[detail.row?.auditStatus] ?? detail.row?.auditStatus }}
        </el-descriptions-item>
        <el-descriptions-item v-if="detail.row?.auditReason" label="审核意见">
          {{ detail.row.auditReason }}
        </el-descriptions-item>
        <el-descriptions-item label="反馈">
          👍 {{ detail.row?.likeCount ?? 0 }} / 👎 {{ detail.row?.dislikeCount ?? 0 }}
          <template v-if="detail.row?.feedbackReasons">，踩原因：{{ detail.row.feedbackReasons }}</template>
        </el-descriptions-item>
      </el-descriptions>
    </el-drawer>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { Search, Back } from '@element-plus/icons-vue'
import { pageAdminMessages } from '../../api/chatAdmin'

const route = useRoute()

// 意图文案与后端 IntentType 对齐
const INTENT_TEXT = { kb_qa: '知识问答', chitchat: '闲聊', oos: '超范围', clarify: '需澄清' }
const intentText = (code) => INTENT_TEXT[code] ?? code

const AUDIT_TEXT = { 0: '未审核', 1: '通过', 2: '部分通过', 3: '未通过' }
const AUDIT_TYPE = { 0: 'info', 1: 'success', 2: 'warning', 3: 'danger' }

const STATUS_TEXT = { 0: '成功', 1: '失败', 2: '生成中断' }
const STATUS_TYPE = { 0: 'success', 1: 'danger', 2: 'warning' }

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = reactive({
  pageNum: 1,
  pageSize: 10,
  sessionId: route.query.sessionId || '',
  userId: '',
  msgRole: null,
  intent: null
})

const detail = reactive({ visible: false, row: null })

const shortSession = (sid) => (sid ? sid.slice(0, 8) + '…' : '-')

function showDetail(row) {
  detail.row = row
  detail.visible = true
}

/** 清掉会话过滤回到全库视角 */
function clearSession() {
  query.sessionId = ''
  fetchList()
}

async function fetchList() {
  loading.value = true
  try {
    const res = await pageAdminMessages({
      ...query,
      sessionId: query.sessionId || undefined,
      userId: query.userId || undefined,
      msgRole: query.msgRole ?? undefined,
      intent: query.intent ?? undefined
    })
    rows.value = res.data.records
    total.value = Number(res.data.total)
  } finally {
    loading.value = false
  }
}

onMounted(fetchList)
</script>

<style scoped>
.page {
  max-width: 1500px;
}

.toolbar {
  margin-bottom: 12px;
}

.toolbar :deep(.el-card__body) {
  padding: 14px 16px;
}

.toolbar-row {
  display: flex;
  align-items: center;
}

.filters {
  display: flex;
  gap: 10px;
  align-items: center;
  flex-wrap: wrap;
}

.table-card :deep(.el-card__body) {
  padding-top: 12px;
}

.pager {
  margin-top: 14px;
  justify-content: flex-end;
}

.feedback {
  font-size: 12px;
  white-space: nowrap;
}

.content {
  margin: 0;
  max-height: 320px;
  overflow: auto;
  font-size: 12px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
