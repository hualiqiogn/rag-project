<template>
  <div class="page">
    <!-- 工具清单是代码里注册的 @Tool，页面只读展示，不做启停开关 -->
    <el-card shadow="never" class="tool-card">
      <template #header>
        <div class="card-header">
          <span>MCP 工具清单</span>
          <el-tag type="info" size="small">WebMVC SSE · /sse</el-tag>
        </div>
      </template>
      <el-table v-loading="toolLoading" :data="tools" stripe border>
        <el-table-column prop="name" label="工具名" width="160" />
        <el-table-column prop="description" label="描述（给外部 Agent 看）" min-width="320" show-overflow-tooltip />
        <el-table-column prop="endpoint" label="端点" width="120" />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
              {{ row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="totalCalls" label="调用" width="90" align="center" />
        <el-table-column prop="successCalls" label="成功" width="90" align="center" />
        <el-table-column prop="failCalls" label="失败" width="90" align="center" />
      </el-table>
    </el-card>

    <!-- 调用日志：筛选 + 翻页 + 详情抽屉 -->
    <el-card shadow="never" class="log-card">
      <template #header>调用日志</template>
      <div class="filters">
        <el-select v-model="query.toolName" placeholder="工具" clearable style="width: 160px"
                   @change="fetchLogs" @clear="fetchLogs">
          <el-option v-for="tool in tools" :key="tool.name" :label="tool.name" :value="tool.name" />
        </el-select>
        <el-input v-model="query.caller" placeholder="调用方" clearable style="width: 180px"
                  @keyup.enter="fetchLogs" @clear="fetchLogs" />
        <el-select v-model="query.status" placeholder="结果" clearable style="width: 110px"
                   @change="fetchLogs">
          <el-option label="成功" :value="0" />
          <el-option label="失败" :value="1" />
        </el-select>
        <el-button type="primary" :icon="Search" @click="fetchLogs">查询</el-button>
      </div>

      <el-table v-loading="logLoading" :data="rows" stripe border>
        <el-table-column prop="toolName" label="工具" width="130" />
        <el-table-column prop="serverName" label="服务" width="160" show-overflow-tooltip />
        <el-table-column prop="caller" label="调用方" width="140" />
        <el-table-column label="结果" width="80" align="center">
          <template #default="{ row }">
            <el-tag :type="row.callStatus === 0 ? 'success' : 'danger'" size="small">
              {{ row.callStatus === 0 ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="90" align="center">
          <template #default="{ row }">{{ row.costTime == null ? '-' : row.costTime + 'ms' }}</template>
        </el-table-column>
        <el-table-column prop="errorMsg" label="异常" min-width="160" show-overflow-tooltip />
        <el-table-column prop="callTime" label="调用时间" width="170" />
        <el-table-column label="详情" width="80" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click="showDetail(row)">查看</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-model:current-page="query.pageNum" v-model:page-size="query.pageSize"
                     :total="total" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50]"
                     class="pager" @current-change="fetchLogs" @size-change="fetchLogs" />
    </el-card>

    <el-drawer v-model="detail.visible" title="MCP 调用详情" size="480px">
      <el-descriptions :column="1" border>
        <el-descriptions-item label="工具">{{ detail.row?.toolName }}</el-descriptions-item>
        <el-descriptions-item label="服务">{{ detail.row?.serverName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="调用方">{{ detail.row?.caller || '-' }}</el-descriptions-item>
        <el-descriptions-item label="耗时">{{ detail.row?.costTime ?? '-' }}ms</el-descriptions-item>
        <el-descriptions-item label="入参">
          <pre class="json">{{ pretty(detail.row?.requestParam) }}</pre>
        </el-descriptions-item>
        <el-descriptions-item label="结果摘要">
          <pre class="json">{{ pretty(detail.row?.responseResult) }}</pre>
        </el-descriptions-item>
        <el-descriptions-item label="异常">{{ detail.row?.errorMsg || '-' }}</el-descriptions-item>
      </el-descriptions>
    </el-drawer>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { Search } from '@element-plus/icons-vue'
import { listMcpTools, pageMcpLogs } from '../../api/mcp'

const toolLoading = ref(false)
const tools = ref([])

const logLoading = ref(false)
const rows = ref([])
const total = ref(0)
const query = reactive({ pageNum: 1, pageSize: 10, toolName: '', caller: '', status: null })

const detail = reactive({ visible: false, row: null })

function pretty(json) {
  if (!json) return '-'
  try {
    return JSON.stringify(JSON.parse(json), null, 2)
  } catch {
    return json
  }
}

function showDetail(row) {
  detail.row = row
  detail.visible = true
}

async function fetchTools() {
  toolLoading.value = true
  try {
    const res = await listMcpTools()
    tools.value = res.data || []
  } finally {
    toolLoading.value = false
  }
}

async function fetchLogs() {
  logLoading.value = true
  try {
    const res = await pageMcpLogs({
      ...query,
      toolName: query.toolName || undefined,
      caller: query.caller || undefined,
      status: query.status ?? undefined
    })
    rows.value = res.data.records
    total.value = Number(res.data.total)
  } finally {
    logLoading.value = false
  }
}

onMounted(() => {
  fetchTools()
  fetchLogs()
})
</script>

<style scoped>
.page {
  max-width: 1400px;
}

.tool-card {
  margin-bottom: 12px;
}

.tool-card :deep(.el-card__body),
.log-card :deep(.el-card__body) {
  padding: 14px 16px;
}

.card-header {
  display: flex;
  align-items: center;
  gap: 10px;
}

.filters {
  display: flex;
  gap: 10px;
  align-items: center;
  margin-bottom: 12px;
}

.pager {
  margin-top: 14px;
  justify-content: flex-end;
}

.json {
  margin: 0;
  max-height: 260px;
  overflow: auto;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
