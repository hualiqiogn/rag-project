<template>
  <div class="page">
    <!-- 欢迎条：把"登录拿到的东西"可视化，学生一眼看到权限体系在起作用 -->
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

    <!-- 指标卡 -->
    <el-row :gutter="16" class="cards">
      <el-col :span="6" v-for="card in cards" :key="card.label">
        <el-card shadow="hover">
          <div class="card-label">{{ card.label }}</div>
          <div class="stat-num">{{ card.value }}</div>
          <div class="card-tip">{{ card.tip }}</div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16">
      <el-col :span="16">
        <el-card shadow="never">
          <template #header>近 7 日问答量趋势（示例数据，阶段 8 接真实统计）</template>
          <div ref="chartRef" class="chart"></div>
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card shadow="never">
          <template #header>我的权限点（由后端下发）</template>
          <div class="perm-box">
            <el-tag v-for="p in userStore.perms.slice(0, 18)" :key="p" size="small" class="perm-tag">
              {{ p }}
            </el-tag>
            <span v-if="!userStore.perms.length" class="empty">当前角色没有任何按钮权限</span>
          </div>
          <el-divider />
          <p class="hint">
            这些字符串来自 <code>sys_menu.perms</code>，前端用
            <code>v-if="userStore.hasPerm('xxx')"</code> 控制按钮显隐。
          </p>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import * as echarts from 'echarts'
import { useUserStore } from '../../stores/user'

const userStore = useUserStore()
const chartRef = ref()

// 菜单树是两层结构，统计数量要连子项一起数
const menuCount = computed(() =>
  userStore.menus.reduce((sum, m) => sum + 1 + (m.children?.length || 0), 0)
)

const cards = [
  { label: '今日问答量', value: '128', tip: '阶段 8 接 chat_message 统计' },
  { label: '知识文档数', value: '356', tip: '阶段 3 接 kb_document 统计' },
  { label: 'Token 消耗', value: '82.4 万', tip: '阶段 8 接调用日志' },
  { label: '命中准确率', value: '91.2%', tip: '阶段 8 接用户反馈' }
]

onMounted(() => {
  const chart = echarts.init(chartRef.value)
  chart.setOption({
    grid: { left: 40, right: 20, top: 30, bottom: 30 },
    tooltip: { trigger: 'axis' },
    xAxis: {
      type: 'category',
      data: ['10-22', '10-23', '10-24', '10-25', '10-26', '10-27', '10-28']
    },
    yAxis: { type: 'value' },
    series: [
      {
        name: '问答量',
        type: 'bar',
        data: [42, 61, 55, 89, 74, 103, 128],
        itemStyle: { color: '#409eff' },
        barWidth: '40%'
      }
    ]
  })
  window.addEventListener('resize', () => chart.resize())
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

.cards {
  margin-top: 0;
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

.perm-box {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  min-height: 120px;
  align-content: flex-start;
}

.perm-tag {
  font-family: Consolas, monospace;
}

.empty {
  color: #c0c4cc;
  font-size: 13px;
}

.hint {
  margin: 0;
  color: #909399;
  font-size: 12px;
  line-height: 1.8;
}

.hint code {
  background: #f2f3f5;
  padding: 1px 4px;
  border-radius: 3px;
  font-family: Consolas, monospace;
}
</style>
