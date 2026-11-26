<template>
  <div class="page">
    <!--
      两类日志共用一个页面：都是"只读 + 筛选 + 翻页"的浏览型表格，
      拆两个菜单只会多两个入口；差异（筛选字段、列）在 tab 内各自维护。
    -->
    <el-tabs v-model="activeTab" class="type-tabs">
      <el-tab-pane label="登录日志" name="login" />
      <el-tab-pane label="操作日志" name="oper" />
    </el-tabs>

    <!-- 工具条：两个 tab 的筛选字段不同，各自渲染 -->
    <el-card shadow="never" class="toolbar">
      <div class="toolbar-row">
        <div class="filters">
          <template v-if="activeTab === 'login'">
            <el-input v-model="loginQuery.username" placeholder="账号" clearable style="width: 180px"
                      @keyup.enter="fetchLogin" @clear="fetchLogin" />
            <el-select v-model="loginQuery.status" placeholder="结果" clearable style="width: 120px"
                       @change="fetchLogin">
              <el-option label="成功" :value="0" />
              <el-option label="失败" :value="1" />
            </el-select>
            <el-button type="primary" :icon="Search" @click="fetchLogin">查询</el-button>
          </template>
          <template v-else>
            <el-input v-model="operQuery.title" placeholder="动作标题" clearable style="width: 180px"
                      @keyup.enter="fetchOper" @clear="fetchOper" />
            <el-input v-model="operQuery.operName" placeholder="操作人" clearable style="width: 140px"
                      @keyup.enter="fetchOper" @clear="fetchOper" />
            <el-select v-model="operQuery.status" placeholder="结果" clearable style="width: 120px"
                       @change="fetchOper">
              <el-option label="成功" :value="0" />
              <el-option label="失败" :value="1" />
            </el-select>
            <el-button type="primary" :icon="Search" @click="fetchOper">查询</el-button>
          </template>
        </div>
      </div>
    </el-card>

    <!-- 登录日志表 -->
    <el-card v-show="activeTab === 'login'" shadow="never" class="table-card">
      <el-table v-loading="loginLoading" :data="loginRows" stripe border>
        <el-table-column prop="username" label="账号" width="120" />
        <el-table-column label="结果" width="80" align="center">
          <template #default="{ row }">
            <el-tag :type="row.loginStatus === 0 ? 'success' : 'danger'" size="small">
              {{ row.loginStatus === 0 ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="msg" label="提示" min-width="180" show-overflow-tooltip />
        <el-table-column prop="ip" label="IP" width="140" />
        <el-table-column prop="browser" label="浏览器" width="100" />
        <el-table-column prop="os" label="操作系统" width="110" />
        <el-table-column prop="loginTime" label="登录时间" width="170" />
      </el-table>
      <el-pagination v-model:current-page="loginQuery.pageNum" v-model:page-size="loginQuery.pageSize"
                     :total="loginTotal" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50]"
                     class="pager" @current-change="fetchLogin" @size-change="fetchLogin" />
    </el-card>

    <!-- 操作日志表 -->
    <el-card v-show="activeTab === 'oper'" shadow="never" class="table-card">
      <el-table v-loading="operLoading" :data="operRows" stripe border>
        <el-table-column prop="title" label="动作" width="130" />
        <el-table-column label="类型" width="80" align="center">
          <template #default="{ row }">{{ typeText(row.businessType) }}</template>
        </el-table-column>
        <el-table-column prop="operName" label="操作人" width="110" />
        <el-table-column prop="method" label="执行方法" min-width="200" show-overflow-tooltip />
        <el-table-column prop="operUrl" label="URL" min-width="160" show-overflow-tooltip />
        <el-table-column prop="operIp" label="IP" width="130" />
        <el-table-column label="耗时" width="90" align="center">
          <template #default="{ row }">{{ row.costTime == null ? '-' : row.costTime + 'ms' }}</template>
        </el-table-column>
        <el-table-column label="结果" width="80" align="center">
          <template #default="{ row }">
            <el-tag :type="row.operStatus === 0 ? 'success' : 'danger'" size="small">
              {{ row.operStatus === 0 ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="errorMsg" label="失败原因" min-width="150" show-overflow-tooltip />
        <el-table-column prop="operTime" label="操作时间" width="170" />
        <el-table-column label="入参" width="80" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click="showDetail(row)">查看</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-model:current-page="operQuery.pageNum" v-model:page-size="operQuery.pageSize"
                     :total="operTotal" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50]"
                     class="pager" @current-change="fetchOper" @size-change="fetchOper" />
    </el-card>

    <!-- 入参/结果详情抽屉 -->
    <el-drawer v-model="detail.visible" title="操作详情" size="480px">
      <el-descriptions :column="1" border>
        <el-descriptions-item label="动作">{{ detail.row?.title }}</el-descriptions-item>
        <el-descriptions-item label="执行方法">{{ detail.row?.method }}</el-descriptions-item>
        <el-descriptions-item label="入参（已脱敏）">
          <pre class="json">{{ pretty(detail.row?.operParam) }}</pre>
        </el-descriptions-item>
        <el-descriptions-item label="返回结果">
          <pre class="json">{{ pretty(detail.row?.jsonResult) }}</pre>
        </el-descriptions-item>
        <el-descriptions-item label="失败原因">{{ detail.row?.errorMsg || '-' }}</el-descriptions-item>
      </el-descriptions>
    </el-drawer>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref, watch } from 'vue'
import { Search } from '@element-plus/icons-vue'
import { pageLoginLogs, pageOperLogs } from '../../api/log'

const activeTab = ref('login')

// ---------------- 登录日志 ----------------
const loginLoading = ref(false)
const loginRows = ref([])
const loginTotal = ref(0)
const loginQuery = reactive({ pageNum: 1, pageSize: 10, username: '', status: null })

// ---------------- 操作日志 ----------------
const operLoading = ref(false)
const operRows = ref([])
const operTotal = ref(0)
const operQuery = reactive({ pageNum: 1, pageSize: 10, title: '', operName: '', status: null })

const detail = reactive({ visible: false, row: null })

/** 业务类型的展示文案（与后端 OperTypeEnum 对齐） */
const TYPE_TEXT = { 0: '其它', 1: '新增', 2: '修改', 3: '删除', 4: '查询', 5: '导出' }
const typeText = (code) => TYPE_TEXT[code] ?? code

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

async function fetchLogin() {
  loginLoading.value = true
  try {
    const res = await pageLoginLogs({ ...loginQuery, status: loginQuery.status ?? undefined })
    loginRows.value = res.data.records
    loginTotal.value = Number(res.data.total)
  } finally {
    loginLoading.value = false
  }
}

async function fetchOper() {
  operLoading.value = true
  try {
    const res = await pageOperLogs({ ...operQuery, status: operQuery.status ?? undefined })
    operRows.value = res.data.records
    operTotal.value = Number(res.data.total)
  } finally {
    operLoading.value = false
  }
}

// 切 tab 时首查一次（v-show 保状态，避免来回切重复请求）
watch(activeTab, (tab) => {
  if (tab === 'oper' && operRows.value.length === 0) {
    fetchOper()
  }
})

onMounted(fetchLogin)
</script>

<style scoped>
.page {
  max-width: 1400px;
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
}

.table-card :deep(.el-card__body) {
  padding-top: 12px;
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
