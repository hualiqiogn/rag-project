<template>
  <div class="stats-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <div>
            <span class="title">场景用量统计</span>
            <span class="subtitle">按场景 × 模型聚合 · 看降级链把 token 花在哪</span>
          </div>
          <el-button :icon="Refresh" @click="load">刷新</el-button>
        </div>
      </template>

      <div v-loading="loading">
        <div ref="chartRef" class="chart"></div>

        <el-table :data="rows" border size="small" row-key="sceneModel">
          <el-table-column prop="sceneName" label="场景" width="130" />
          <el-table-column prop="scene" label="编码" width="110" />
          <el-table-column prop="modelCode" label="模型编码" min-width="160" />
          <el-table-column prop="calls" label="调用次数" width="110" align="right" />
          <el-table-column prop="tokens" label="Token 消耗" width="130" align="right" />
          <el-table-column label="平均耗时" width="120" align="right">
            <template #default="{ row }">{{ row.avgCostMillis }} ms</template>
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
import { getSceneStats } from '../../api/stats'

const loading = ref(false)
const rows = ref([])
const chartRef = ref(null)
let chart = null
let resizeObserver = null

function renderChart() {
  if (!chartRef.value) {
    return
  }
  if (!chart) {
    chart = echarts.init(chartRef.value)
  }
  const categories = rows.value.map((r) => `${r.sceneName || r.scene} / ${r.modelCode}`)
  chart.setOption({
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    grid: { left: 10, right: 30, top: 20, bottom: 10, containLabel: true },
    xAxis: { type: 'value' },
    yAxis: { type: 'category', data: [...categories].reverse() },
    series: [{
      type: 'bar',
      name: 'Token 消耗',
      data: rows.value.map((r) => r.tokens || 0).reverse(),
      itemStyle: { color: '#67c23a' }
    }]
  }, true)
}

async function load() {
  loading.value = true
  try {
    const res = await getSceneStats()
    rows.value = (res.data || []).map((item) => ({
      ...item,
      sceneModel: `${item.scene}-${item.modelCode}`
    }))
    renderChart()
  } catch (e) {
    ElMessage.error('加载场景统计失败：' + (e.message || '未知错误'))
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
.chart { height: 280px; margin-bottom: 16px; }
</style>
