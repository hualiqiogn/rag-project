<template>
  <div class="page">
    <!-- 欢迎条：把"登录拿到的东西"可视化，一眼看到权限体系在起作用 -->
    <el-card shadow="never" class="welcome">
      <div class="welcome-row">
        <div>
          <h2 class="hello">你好，{{ userStore.displayName }} 👋</h2>
          <p class="sub">
            当前角色
            <el-tag :type="userStore.isAdmin ? 'danger' : 'info'" size="small" effect="dark">
              {{ userStore.roles.join(' / ') || '无角色' }}
            </el-tag>
            · 可访问菜单 {{ menuCount }} 项 · 按钮权限 {{ userStore.perms.length }} 项
          </p>
        </div>
        <div class="welcome-right">
          <span class="label">上次登录</span>
          <span class="value">{{ userStore.userInfo?.lastLoginTime || '本次是首次登录' }}</span>
        </div>
      </div>
    </el-card>

    <!-- 四张指标卡：全部真实数据；括号内为小字 -->
    <el-row :gutter="16" class="cards" v-loading="overviewLoading">
      <el-col :span="6">
        <el-card shadow="hover">
          <div class="card-label">今日提问</div>
          <div class="stat-num">{{ overview ? fmt(overview.todayQuestions) : '--' }}</div>
          <div class="card-tip">累计 {{ overview ? fmt(overview.totalQuestions) : '--' }}</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover">
          <div class="card-label">今日 Token</div>
          <div class="stat-num">{{ overview ? fmt(overview.todayTokens) : '--' }}</div>
          <div class="card-tip">累计 {{ overview ? fmt(overview.totalTokens) : '--' }}</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover">
          <div class="card-label">检索命中率</div>
          <div class="stat-num">{{ overview ? pct(overview.hitRate) : '--' }}</div>
          <div class="card-tip">
            kb_qa {{ overview ? overview.kbQaCount ?? 0 : '--' }} 条 / 无引用
            {{ overview ? overview.noAnswerCount ?? 0 : '--' }} 条
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover">
          <div class="card-label">今日调用</div>
          <div class="stat-num">{{ overview ? fmt(overview.todayCalls) : '--' }}</div>
          <div class="card-tip" v-if="overview">
            失败 {{ overview.todayFailCalls ?? 0 }} 次 · 失败率 {{ pct(overview.failRate) }} ·
            均耗时 {{ sec(overview.avgCostMillis) }}
          </div>
          <div class="card-tip" v-else>--</div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16">
      <!-- 左：趋势图。header 右侧切 7/14/30 天，只 setOption 不重新 init -->
      <el-col :span="16">
        <el-card shadow="never" v-loading="trendLoading">
          <template #header>
            <div class="card-head">
              <span>问答与 Token 趋势</span>
              <el-radio-group v-model="trendDays" size="small" @change="loadTrend">
                <el-radio-button :value="7">7 天</el-radio-button>
                <el-radio-button :value="14">14 天</el-radio-button>
                <el-radio-button :value="30">30 天</el-radio-button>
              </el-radio-group>
            </div>
          </template>
          <div v-if="trendEmpty" class="chart-empty">
            <el-empty description="还没有趋势数据" :image-size="70" />
          </div>
          <div v-show="!trendEmpty" ref="trendRef" class="chart"></div>
        </el-card>
      </el-col>
      <!-- 右：场景占比饼图，value=tokens -->
      <el-col :span="8">
        <el-card shadow="never" v-loading="sceneLoading">
          <template #header>场景调用占比（按 Token）</template>
          <div v-if="sceneEmpty" class="chart-empty">
            <el-empty description="还没有调用数据" :image-size="70" />
          </div>
          <div v-show="!sceneEmpty" ref="sceneRef" class="chart"></div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 全宽：模型调用 TOP5，横向条形 -->
    <el-card shadow="never" v-loading="overviewLoading">
      <template #header>模型调用 TOP5</template>
      <div v-if="topModelEmpty" class="chart-empty">
        <el-empty description="还没有模型调用记录" :image-size="70" />
      </div>
      <div v-show="!topModelEmpty" ref="topRef" class="chart top-chart"></div>
    </el-card>

    <!-- 全宽：无答案问题 TOP——运营价值最高的一份清单：反复问而库里答不上的，该补文档了 -->
    <el-card shadow="never" v-loading="noAnswerLoading">
      <template #header>
        <div class="card-head">
          <span>无答案问题 TOP20</span>
          <span class="card-sub">知识问答召回了 0 块的问题，按提问次数排序</span>
        </div>
      </template>
      <el-empty v-if="noAnswerEmpty" description="暂无无答案提问——命中率不错" :image-size="70" />
      <el-table v-else :data="noAnswerRows" stripe border size="small">
        <el-table-column type="index" label="#" width="60" align="center" />
        <el-table-column prop="question" label="问题原文" min-width="360" show-overflow-tooltip />
        <el-table-column prop="askCount" label="提问次数" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="row.askCount >= 5 ? 'danger' : (row.askCount >= 2 ? 'warning' : 'info')" size="small">
              {{ row.askCount }} 次
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="lastAskTime" label="最近提问" width="170" align="center" />
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import * as echarts from 'echarts'
import { useUserStore } from '../../stores/user'
import { getOverview, getSceneShare, getTrend, getNoAnswerTop } from '../../api/stats'

const userStore = useUserStore()

/* ---------------- 总览 ---------------- */
const overview = ref(null)
const overviewLoading = ref(false)

// 菜单树是两层结构，统计数量要连子项一起数
const menuCount = computed(() =>
  userStore.menus.reduce((sum, m) => sum + 1 + (m.children?.length || 0), 0)
)

/* ---------------- 图表实例与容器 ---------------- */
const trendRef = ref()
const sceneRef = ref()
const topRef = ref()
let trendChart = null
let sceneChart = null
let topChart = null
let resizeObserver = null

const trendDays = ref(14)
const trendData = ref([])
const trendLoading = ref(false)
const sceneData = ref([])
const sceneLoading = ref(false)

const trendEmpty = computed(() => !trendLoading.value && trendData.value.length === 0)
const sceneEmpty = computed(() => !sceneLoading.value && sceneData.value.length === 0)
const topModelEmpty = computed(() =>
  !overviewLoading.value && !(overview.value?.topModels || []).length
)

/** 饼图固定色板，按序取色——echarts 默认色板会随数据数量漂移 */
const SCENE_COLORS = ['#409eff', '#67c23a', '#e6a23c', '#f56c6c', '#909399']

/* ---------------- 数字格式化 ---------------- */

/** >10000 显示 "x.x 万"，其余原样 */
function fmt(n) {
  const v = Number(n) || 0
  return v > 10000 ? (v / 10000).toFixed(1) + ' 万' : String(v)
}

/** 比率(0~1) → 百分比，保留 1 位小数 */
function pct(rate) {
  return ((Number(rate) || 0) * 100).toFixed(1) + '%'
}

/** 毫秒 → 秒，保留 1 位 */
function sec(ms) {
  return ((Number(ms) || 0) / 1000).toFixed(1) + 's'
}

/* ---------------- 数据加载 ---------------- */

async function loadOverview() {
  overviewLoading.value = true
  try {
    const res = await getOverview()
    overview.value = res.data || null
    renderTop()
  } catch {
    // 拦截器已提示；区块显示 "--"，不白屏
    overview.value = null
  } finally {
    overviewLoading.value = false
  }
}

async function loadTrend() {
  trendLoading.value = true
  try {
    const res = await getTrend(trendDays.value)
    trendData.value = res.data || []
    renderTrend()
  } catch {
    trendData.value = []
  } finally {
    trendLoading.value = false
  }
}

async function loadScene() {
  sceneLoading.value = true
  try {
    const res = await getSceneShare()
    sceneData.value = res.data || []
    renderScene()
  } catch {
    sceneData.value = []
  } finally {
    sceneLoading.value = false
  }
}

/* ---------------- 图表渲染（每个图只 init 一次） ---------------- */

function renderTrend() {
  if (!trendRef.value || !trendData.value.length) {
    return
  }
  if (!trendChart) {
    trendChart = echarts.init(trendRef.value)
  }
  trendChart.setOption({
    grid: { left: 56, right: 56, top: 40, bottom: 30 },
    tooltip: { trigger: 'axis' },
    legend: { data: ['提问数', 'Token'], top: 0 },
    xAxis: {
      type: 'category',
      // date.slice(5)："2026-11-16" → "11-16"，轴上放得下
      data: trendData.value.map((d) => d.date.slice(5))
    },
    // 双 y 轴：提问数和 token 量级差两个数量级，一根轴必然一根趴地上
    yAxis: [
      { type: 'value', name: '提问数', minInterval: 1 },
      { type: 'value', name: 'Token', splitLine: { show: false } }
    ],
    series: [
      {
        name: '提问数',
        type: 'bar',
        data: trendData.value.map((d) => d.questions),
        itemStyle: { color: '#409eff' },
        barWidth: '40%'
      },
      {
        name: 'Token',
        type: 'line',
        yAxisIndex: 1,
        data: trendData.value.map((d) => d.tokens),
        smooth: true,
        itemStyle: { color: '#67c23a' }
      }
    ]
  })
}

function renderScene() {
  if (!sceneRef.value || !sceneData.value.length) {
    return
  }
  if (!sceneChart) {
    sceneChart = echarts.init(sceneRef.value)
  }
  sceneChart.setOption({
    tooltip: {
      trigger: 'item',
      formatter: (p) =>
        `${p.name}<br/>Token ${fmt(p.value)}（${(p.data.percent * 100).toFixed(1)}%）<br/>` +
        `调用 ${p.data.calls} 次 · 均次 ${p.data.avgTokens} token`
    },
    legend: { bottom: 0, type: 'scroll' },
    series: [
      {
        type: 'pie',
        radius: ['40%', '68%'],
        center: ['50%', '44%'],
        // percent/avgTokens/calls 挂在 data 上，tooltip 才拿得到
        data: sceneData.value.map((s, i) => ({
          name: s.sceneName || s.scene,
          value: s.tokens || 0,
          percent: s.percent || 0,
          calls: s.calls || 0,
          avgTokens: s.avgTokens || 0,
          itemStyle: { color: SCENE_COLORS[i % SCENE_COLORS.length] }
        })),
        label: { formatter: '{b}: {d}%' }
      }
    ]
  })
}

function renderTop() {
  const models = overview.value?.topModels || []
  if (!topRef.value || !models.length) {
    return
  }
  if (!topChart) {
    topChart = echarts.init(topRef.value)
  }
  const codes = models.map((m) => m.modelCode)
  // 名称过长省略中间，悬浮 tooltip 看全名
  const short = (s) => (s.length > 18 ? s.slice(0, 8) + '…' + s.slice(-8) : s)
  topChart.setOption({
    grid: { left: 8, right: 40, top: 10, bottom: 10, containLabel: true },
    tooltip: {
      trigger: 'item',
      formatter: (p) => {
        // y 轴与 series 都做了 reverse，p.dataIndex 是反转后的下标；
        // 取 token 时必须按同样规则反算回原始 models 数组，否则模型与数字对不上。
        const source = models[models.length - 1 - p.dataIndex]
        return `${p.name}<br/>调用 ${p.value} 次 · Token ${fmt(source?.tokens || 0)}`
      }
    },
    xAxis: { type: 'value', minInterval: 1 },
    yAxis: {
      type: 'category',
      // 倒序数据 + 正序 y 轴 = 第一名显示在最上面
      data: [...codes].reverse().map(short),
      axisLabel: { color: '#606266' }
    },
    series: [
      {
        type: 'bar',
        // y 轴数据反转了，series 也要同步反转
        data: [...models.map((m) => m.calls || 0)].reverse(),
        itemStyle: { color: '#409eff' },
        barWidth: '55%',
        label: { show: true, position: 'right', color: '#909399' }
      }
    ]
  })
}

/* ---------------- 无答案问题 TOP ---------------- */
const noAnswerRows = ref([])
const noAnswerLoading = ref(false)
const noAnswerEmpty = computed(() => noAnswerRows.value.length === 0)

async function loadNoAnswer() {
  noAnswerLoading.value = true
  try {
    const res = await getNoAnswerTop(20)
    noAnswerRows.value = res.data || []
  } finally {
    noAnswerLoading.value = false
  }
}

/* ---------------- 生命周期 ---------------- */

onMounted(async () => {
  // 三接口并行；Promise.allSettled 保证单个失败不拖垮其他区块
  await Promise.allSettled([loadOverview(), loadTrend(), loadScene(), loadNoAnswer()])

  // 侧边栏折叠不触发 window.resize，必须用 ResizeObserver 盯容器
  resizeObserver = new ResizeObserver(() => {
    trendChart?.resize()
    sceneChart?.resize()
    topChart?.resize()
  })
  if (trendRef.value) {
    resizeObserver.observe(trendRef.value)
  }
  if (sceneRef.value) {
    resizeObserver.observe(sceneRef.value)
  }
  if (topRef.value) {
    resizeObserver.observe(topRef.value)
  }
})

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  trendChart?.dispose()
  sceneChart?.dispose()
  topChart?.dispose()
})
</script>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.welcome-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.hello {
  margin: 0 0 6px;
  font-size: 20px;
  color: #1f2d3d;
}

.sub {
  margin: 0;
  color: #909399;
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 6px;
}

.welcome-right {
  text-align: right;
  color: #909399;
  font-size: 12px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.welcome-right .value {
  color: #303133;
  font-size: 14px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.card-sub {
  color: #909399;
  font-size: 12px;
  font-weight: normal;
}

.card-label {
  color: #909399;
  font-size: 13px;
}

.stat-num {
  font-size: 28px;
  font-weight: bold;
  color: #303133;
  margin: 6px 0 4px;
}

.card-tip {
  color: #c0c4cc;
  font-size: 12px;
}

.chart {
  height: 340px;
}

.top-chart {
  height: 220px;
}

.chart-empty {
  height: 340px;
  display: flex;
  align-items: center;
  justify-content: center;
}
</style>
