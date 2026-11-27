<template>
  <div class="fetch-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <div>
            <span class="title">数据抓取</span>
            <span class="subtitle">采集任务的执行日志与抓取结果，按任务维度查看</span>
          </div>
          <el-button :icon="Refresh" @click="loadTasks">刷新</el-button>
        </div>
      </template>

      <el-form :inline="true" class="filter">
        <el-form-item label="采集任务">
          <el-select v-model="taskId" filterable clearable placeholder="请选择任务" style="width: 280px"
                     @change="loadLogs">
            <el-option v-for="t in tasks" :key="t.id" :label="t.taskName" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="loadLogs">查询日志</el-button>
        </el-form-item>
      </el-form>

      <el-table v-if="taskId" :data="logs" v-loading="loading" border size="small" row-key="id">
        <el-table-column prop="crawlTime" label="抓取时间" width="170" />
        <el-table-column prop="url" label="来源 URL" min-width="240" show-overflow-tooltip />
        <el-table-column label="结果" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.crawlStatus === 0 ? 'success' : 'danger'" size="small">
              {{ row.crawlStatus === 0 ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="itemCount" label="条数" width="80" align="right" />
        <el-table-column label="耗时" width="100" align="right">
          <template #default="{ row }">{{ row.costTime }} ms</template>
        </el-table-column>
        <el-table-column prop="message" label="说明" min-width="200" show-overflow-tooltip />
      </el-table>
      <el-empty v-else description="请先选择一个采集任务" :image-size="70" />

      <el-pagination v-if="taskId" class="pager" background
                     layout="total, sizes, prev, pager, next"
                     :total="total" v-model:current-page="query.pageNum"
                     v-model:page-size="query.pageSize" :page-sizes="[10, 20, 50]"
                     @current-change="loadLogs" @size-change="loadLogs" />
    </el-card>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import { getTaskLogs, getTaskPage } from '../../api/crawl'

const loading = ref(false)
const tasks = ref([])
const taskId = ref(null)
const logs = ref([])
const total = ref(0)
const query = reactive({ pageNum: 1, pageSize: 10 })

async function loadTasks() {
  try {
    const res = await getTaskPage({ pageNum: 1, pageSize: 100 })
    tasks.value = res.data.records || []
  } catch (e) {
    ElMessage.error('加载采集任务失败：' + (e.message || '未知错误'))
  }
}

async function loadLogs() {
  if (!taskId.value) {
    logs.value = []
    total.value = 0
    return
  }
  loading.value = true
  try {
    const res = await getTaskLogs(taskId.value, {
      pageNum: query.pageNum,
      pageSize: query.pageSize
    })
    logs.value = res.data.records || []
    total.value = Number(res.data.total || 0)
  } catch (e) {
    ElMessage.error('加载抓取日志失败：' + (e.message || '未知错误'))
  } finally {
    loading.value = false
  }
}

onMounted(loadTasks)
</script>

<style scoped>
.card-header { display: flex; align-items: center; justify-content: space-between; }
.title { font-size: 16px; font-weight: 600; }
.subtitle { margin-left: 12px; color: #909399; font-size: 12px; }
.filter { margin-bottom: 8px; }
.pager { margin-top: 14px; justify-content: flex-end; }
</style>
