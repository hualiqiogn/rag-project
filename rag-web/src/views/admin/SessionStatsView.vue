<template>
  <div class="stats-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <div>
            <span class="title">会话活跃度统计</span>
            <span class="subtitle">近 30 天 · 新建会话 / 活跃会话 / 消息量</span>
          </div>
          <el-button :icon="Refresh" @click="load">刷新</el-button>
        </div>
      </template>

      <div v-loading="loading">
        <el-row :gutter="16" class="summary" v-if="rows.length">
          <el-col :span="8"><el-statistic title="30天新建会话" :value="sum('newSessions')" /></el-col>
          <el-col :span="8"><el-statistic title="活跃会话人次" :value="sum('activeSessions')" /></el-col>
          <el-col :span="8"><el-statistic title="消息总数" :value="sum('messages')" /></el-col>
        </el-row>

        <div ref="chartRef" class="chart"></div>

        <el-table :data="[...rows].reverse()" border size="small" row-key="date" max-height="420">
          <el-table-column prop="date" label="日期" width="130" />
          <el-table-column prop="newSessions" label="新建会话" width="120" align="right" />
          <el-table-column prop="activeSessions" label="活跃会话" width="120" align="right" />
          <el-table-column prop="messages" label="消息数" width="120" align="right" />
        </el-table>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import * as echarts from 'echarts'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { getSessionStats } from '../../api/stats'

const loading = ref(false)
const rows = ref([])
const chartRef = ref(null)
let chart = null
let resizeObserver = null

const sum = (key) => rows.value.reduce((acc, row) => acc + (row[key] || 0), 0)

function renderChart() {
  if (!chartRef.value) {
    return
  }
  if (!chart) {
    chart = echarts.init(chartRef.value)
  }
  chart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { data: ['新建会话', '活跃会话', '消息数'], bottom: 0 },
    grid: { left: 10, right: 24, top: 20, bottom: 40, containLabel: true },
    xAxis: { type: 'category', data: rows.value.map((r) => r.date) },
    yAxis: { type: 'value', minInterval: 1 },
    series: [
      { name: '新建会话', type: 'line', smooth: true, data: rows.value.map((r) => r.newSessions || 0) },
      { name: '活跃会话', type: 'line', smooth: true, data: rows.value.map((r) => r.activeSessions || 0) },
      { name: '消息数', type: 'line', smooth: true, data: rows.value.map((r) => r.messages || 0) }
    ]
  }, true)
}

async function load() {
  loading.value = true
  try {
    const res = await getSessionStats()
    rows.value = res.data || []
    renderChart()
  } catch (e) {
    ElMessage.error('加载会话统计失败：' + (e.message || '未知错误'))
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  await load()
  if (chartRef.value) {
    resizeObserver = new ResizeObserver(() => chart?.resize())
    resizeObserver.observe(chartRef.value)
  }
})

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  chart?.dispose()
})
</script>

<style scoped>
.card-header { display: flex; align-items: center; justify-content: space-between; }
.title { font-size: 16px; font-weight: 600; }
.subtitle { margin-left: 12px; color: #909399; font-size: 12px; }
.summary { margin-bottom: 18px; }
.chart { height: 280px; margin-bottom: 16px; }
</style>
