<template>
  <div class="stats-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span class="title">模型用量统计</span>
          <el-button :icon="Refresh" @click="load">刷新</el-button>
        </div>
      </template>

      <div v-loading="loading">
        <el-row :gutter="16" class="summary" v-if="rows.length">
          <el-col :span="6"><el-statistic title="模型数" :value="rows.length" /></el-col>
          <el-col :span="6"><el-statistic title="总调用次数" :value="sum('calls')" /></el-col>
          <el-col :span="6"><el-statistic title="总 Token" :value="sum('tokens')" /></el-col>
          <el-col :span="6"><el-statistic title="失败次数" :value="sum('failCalls')" /></el-col>
        </el-row>

        <div ref="chartRef" class="chart"></div>

        <el-table :data="rows" border size="small" row-key="modelCode">
          <el-table-column prop="modelCode" label="模型编码" min-width="180" />
          <el-table-column prop="calls" label="调用次数" width="110" align="right" />
          <el-table-column prop="failCalls" label="失败次数" width="110" align="right">
            <template #default="{ row }">
              <span :class="{ 'danger-text': row.failCalls > 0 }">{{ row.failCalls }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="tokens" label="Token 消耗" width="130" align="right" />
          <el-table-column label="平均耗时" width="120" align="right">
            <template #default="{ row }">{{ row.avgCostMillis }} ms</template>
          </el-table-column>
          <el-table-column label="失败率" width="110" align="right">
            <template #default="{ row }">
              {{ row.calls ? ((row.failCalls / row.calls) * 100).toFixed(1) : '0.0' }}%
            </template>
          </el-table-column>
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
import { getModelStats } from '../../api/stats'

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
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    grid: { left: 10, right: 30, top: 20, bottom: 10, containLabel: true },
    xAxis: { type: 'value', minInterval: 1 },
    yAxis: {
      type: 'category',
      data: rows.value.map((r) => r.modelCode).reverse()
    },
    series: [{
      type: 'bar',
      name: '调用次数',
      data: rows.value.map((r) => r.calls || 0).reverse(),
      itemStyle: { color: '#409eff' }
    }]
  }, true)
}

async function load() {
  loading.value = true
  try {
    const res = await getModelStats()
    rows.value = res.data || []
    renderChart()
  } catch (e) {
    ElMessage.error('加载模型统计失败：' + (e.message || '未知错误'))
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
.summary { margin-bottom: 18px; }
.chart { height: 260px; margin-bottom: 16px; }
.danger-text { color: #f56c6c; font-weight: 600; }
</style>
