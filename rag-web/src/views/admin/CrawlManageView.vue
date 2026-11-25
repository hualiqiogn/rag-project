<template>
  <div class="page">
    <!-- 工具条 -->
    <el-card shadow="never" class="toolbar">
      <div class="toolbar-row">
        <div class="filters">
          <el-input v-model="query.keyword" placeholder="搜索任务名称" clearable style="width: 200px"
                    :prefix-icon="Search" @keyup.enter="handleSearch" @clear="handleSearch" />
          <el-select v-model="query.sourceType" placeholder="来源类型" clearable style="width: 150px"
                     @change="handleSearch">
            <el-option label="内置样例 mock" value="mock" />
            <el-option label="开放接口 api" value="api" />
            <el-option label="网页抓取 web" value="web" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
        <div class="actions">
          <el-button v-if="userStore.hasPerm('crawl:task:add')" type="primary" :icon="Plus"
                     @click="openDialog()">新增任务</el-button>
        </div>
      </div>
    </el-card>

    <!-- 列表 -->
    <el-card shadow="never" class="table-card">
      <el-table v-loading="loading" :data="rows" stripe border style="width: 100%">
        <el-table-column prop="taskName" label="任务名称" min-width="180" show-overflow-tooltip />
        <el-table-column label="来源" width="120" align="center">
          <template #default="{ row }">
            <el-tag :type="sourceTag(row.sourceType)" size="small">{{ sourceLabel(row.sourceType) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="落库知识库" width="130" show-overflow-tooltip>
          <template #default="{ row }">{{ row.kbName || '—' }}</template>
        </el-table-column>
        <el-table-column label="定时" width="140" align="center">
          <template #default="{ row }">
            <span v-if="row.cronExpr" class="mono">{{ row.cronExpr }}</span>
            <span v-else class="muted">手动</span>
          </template>
        </el-table-column>
        <el-table-column label="启用" width="80" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
              {{ row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="运行态" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.runStatus === 1" type="warning" size="small" effect="dark">
              <el-icon class="is-loading"><Loading /></el-icon> 运行中
            </el-tag>
            <span v-else class="muted">空闲</span>
          </template>
        </el-table-column>
        <el-table-column label="统计" width="150" align="center">
          <template #default="{ row }">
            <span class="stat">共 {{ row.totalCount || 0 }} · 新 {{ row.successCount || 0 }}</span>
          </template>
        </el-table-column>
        <el-table-column label="上次结果" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.lastMessage" :class="{ danger: row.lastMessage.includes('失败') }">
              {{ row.lastMessage }}
            </span>
            <span v-else class="muted">未执行</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="230" align="center" fixed="right">
          <template #default="{ row }">
            <el-button v-if="userStore.hasPerm('crawl:task:run')" link type="primary"
                       :disabled="row.runStatus === 1" @click="handleRun(row)">执行</el-button>
            <el-button v-if="userStore.hasPerm('crawl:log:list')" link type="info"
                       @click="openLogs(row)">日志</el-button>
            <el-button v-if="userStore.hasPerm('crawl:task:edit')" link type="primary"
                       :disabled="row.runStatus === 1" @click="openDialog(row)">编辑</el-button>
            <el-button v-if="userStore.hasPerm('crawl:task:remove')" link type="danger"
                       :disabled="row.runStatus === 1" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination class="pager" background layout="total, sizes, prev, pager, next"
                     :total="total" :current-page="query.pageNum" :page-size="query.pageSize"
                     :page-sizes="[10, 20, 50]"
                     @current-change="handlePageChange" @size-change="handleSizeChange" />
    </el-card>

    <!-- 新增 / 编辑 -->
    <el-dialog v-model="dialogVisible" :title="form.id ? '编辑采集任务' : '新增采集任务'" width="700px"
               @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item label="任务名称" prop="taskName">
          <el-input v-model="form.taskName" maxlength="100" placeholder="如：Europe PMC 文献采集" />
        </el-form-item>
        <el-form-item label="来源类型" prop="sourceType">
          <el-radio-group v-model="form.sourceType" @change="handleSourceTypeChange">
            <el-radio value="mock">内置样例</el-radio>
            <el-radio value="api">开放接口</el-radio>
            <el-radio value="web">网页抓取</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="form.sourceType !== 'mock'" label="来源地址" prop="sourceUrl">
          <el-input v-model="form.sourceUrl" placeholder="https://..." />
        </el-form-item>

        <!-- 三种来源的参数结构完全不同，按类型切换表单，提交时只带本类型的键 -->
        <template v-if="form.sourceType === 'mock'">
          <el-form-item label="生成条数">
            <el-input-number v-model="mockCfg.count" :min="1" :max="50" />
          </el-form-item>
          <el-form-item label="文档主题">
            <el-input v-model="mockCfg.topic" placeholder="如：糖尿病饮食管理" />
          </el-form-item>
        </template>

        <template v-if="form.sourceType === 'api'">
          <el-form-item label="数组路径">
            <el-input v-model="apiCfg.itemsPath" placeholder="resultList.result" />
            <div class="tip">JSON 里装条目的那层路径，用点分隔</div>
          </el-form-item>
          <el-form-item label="标题字段">
            <el-input v-model="apiCfg.titleField" placeholder="title" />
          </el-form-item>
          <el-form-item label="正文字段">
            <el-input v-model="apiCfg.contentField" placeholder="abstractText" />
          </el-form-item>
          <el-form-item label="URL 字段">
            <el-input v-model="apiCfg.urlField" placeholder="doi" />
          </el-form-item>
          <el-form-item label="URL 前缀">
            <el-input v-model="apiCfg.urlPrefix" placeholder="https://doi.org/" />
            <div class="tip">去重靠这个拼出来的完整 URL，一定要能唯一标识一条内容</div>
          </el-form-item>
          <el-form-item label="最多条数">
            <el-input-number v-model="apiCfg.maxItems" :min="1" :max="50" />
          </el-form-item>
        </template>

        <template v-if="form.sourceType === 'web'">
          <el-form-item label="正文选择器">
            <el-input v-model="webCfg.contentSelector" placeholder="article" />
            <div class="tip">CSS 选择器，如 article / .content / #main</div>
          </el-form-item>
          <el-form-item label="抓取模式">
            <el-select v-model="webCfg.mode" style="width: 100%">
              <el-option label="整页一条（single）" value="single" />
              <el-option label="按选择器拆多条（list）" value="list" />
            </el-select>
          </el-form-item>
          <el-form-item label="最多条数">
            <el-input-number v-model="webCfg.maxItems" :min="1" :max="50" />
          </el-form-item>
        </template>

        <el-form-item label="落库知识库" prop="kbId">
          <el-select v-model="form.kbId" placeholder="选择知识库" style="width: 100%">
            <el-option v-for="kb in kbOptions" :key="kb.id" :label="kb.kbName" :value="kb.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="定时 cron">
          <el-input v-model="form.cronExpr" placeholder="留空=仅手动；如 0 0 3 * * ? 表示每天 3 点" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" />
          <span class="hint">停用的任务不参与定时调度，但仍可手动执行</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- 执行日志抽屉 -->
    <el-drawer v-model="logVisible" :title="`执行日志 · ${currentTask?.taskName || ''}`" size="760px">
      <el-table v-loading="logLoading" :data="logRows" stripe border size="small">
        <el-table-column label="结果" width="80" align="center">
          <template #default="{ row }">
            <el-tag :type="row.crawlStatus === 0 ? 'success' : 'danger'" size="small">
              {{ row.crawlStatus === 0 ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="message" label="说明" min-width="260" show-overflow-tooltip />
        <el-table-column prop="itemCount" label="入库" width="70" align="center" />
        <el-table-column prop="costTime" label="耗时" width="90" align="center">
          <template #default="{ row }">{{ row.costTime }}ms</template>
        </el-table-column>
        <el-table-column prop="crawlTime" label="时间" width="170" />
      </el-table>
      <el-pagination class="pager" background layout="total, prev, pager, next"
                     :total="logTotal" :current-page="logQuery.pageNum" :page-size="logQuery.pageSize"
                     @current-change="handleLogPageChange" />
    </el-drawer>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Loading, Plus, Refresh, Search } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'
import {
  createTask, deleteTask, getKbOptions, getTaskLogs, getTaskPage, runTask, updateTask
} from '../../api/crawl'

const userStore = useUserStore()

const loading = ref(false)
const saving = ref(false)
const rows = ref([])
const total = ref(0)
const kbOptions = ref([])

const query = reactive({ pageNum: 1, pageSize: 10, keyword: '', sourceType: '' })

const dialogVisible = ref(false)
const formRef = ref()
const form = reactive({
  id: null, taskName: '', sourceType: 'mock', sourceUrl: '',
  cronExpr: '', kbId: null, status: 0
})

// 三种来源的参数分开存：切换类型时互不覆盖，提交时只组装当前类型的
const mockCfg = reactive({ count: 3, topic: '内置样例主题' })
const apiCfg = reactive({
  itemsPath: 'resultList.result', titleField: 'title', contentField: 'abstractText',
  urlField: 'doi', urlPrefix: 'https://doi.org/', maxItems: 3
})
const webCfg = reactive({ contentSelector: 'article', mode: 'single', maxItems: 1 })

const rules = {
  taskName: [{ required: true, message: '请输入任务名称', trigger: 'blur' }],
  sourceType: [{ required: true, message: '请选择来源类型', trigger: 'change' }],
  kbId: [{ required: true, message: '请选择落库知识库', trigger: 'change' }]
}

const logVisible = ref(false)
const logLoading = ref(false)
const logRows = ref([])
const logTotal = ref(0)
const currentTask = ref(null)
const logQuery = reactive({ pageNum: 1, pageSize: 10 })

// 有任务在跑时自动刷新，用户不用手动点查询
let pollTimer = null

const sourceLabel = (v) => ({ mock: '内置样例', api: '开放接口', web: '网页抓取' }[v] || v)
const sourceTag = (v) => ({ mock: 'info', api: 'success', web: 'warning' }[v] || '')

async function loadRows(silent = false) {
  if (!silent) loading.value = true
  try {
    const res = await getTaskPage({ ...query })
    rows.value = res.data.records
    total.value = res.data.total
  } finally {
    loading.value = false
  }
}

async function loadKbOptions() {
  const res = await getKbOptions()
  kbOptions.value = res.data
}

function handleSearch() {
  query.pageNum = 1
  loadRows()
}

function handleReset() {
  query.keyword = ''
  query.sourceType = ''
  query.pageNum = 1
  loadRows()
}

function handlePageChange(page) {
  query.pageNum = page
  loadRows()
}

function handleSizeChange(size) {
  query.pageSize = size
  query.pageNum = 1
  loadRows()
}

function handleSourceTypeChange() {
  // 切换类型时清掉 URL 的校验痕迹，避免上一类型的报错残留
  formRef.value?.clearValidate('sourceUrl')
}

function openDialog(row) {
  if (row) {
    form.id = row.id
    form.taskName = row.taskName
    form.sourceType = row.sourceType
    form.sourceUrl = row.sourceUrl || ''
    form.cronExpr = row.cronExpr || ''
    form.kbId = row.kbId
    form.status = row.status
    // 把库里的 JSON 还原回各自表单
    let cfg = {}
    try {
      cfg = JSON.parse(row.crawlConfig || '{}')
    } catch (e) {
      cfg = {}
    }
    if (row.sourceType === 'mock') {
      mockCfg.count = cfg.count || 3
      mockCfg.topic = cfg.topic || '内置样例主题'
    } else if (row.sourceType === 'api') {
      Object.assign(apiCfg, {
        itemsPath: cfg.itemsPath || 'items',
        titleField: cfg.titleField || 'title',
        contentField: cfg.contentField || 'content',
        urlField: cfg.urlField || 'url',
        urlPrefix: cfg.urlPrefix || '',
        maxItems: cfg.maxItems || 10
      })
    } else if (row.sourceType === 'web') {
      Object.assign(webCfg, {
        contentSelector: cfg.contentSelector || 'article',
        mode: cfg.mode || 'single',
        maxItems: cfg.maxItems || 1
      })
    }
  }
  dialogVisible.value = true
}

function resetForm() {
  form.id = null
  form.taskName = ''
  form.sourceType = 'mock'
  form.sourceUrl = ''
  form.cronExpr = ''
  form.kbId = null
  form.status = 0
  formRef.value?.clearValidate()
}

/** 只提交当前类型需要的键，别把别的类型的参数混进去 */
function buildConfig() {
  if (form.sourceType === 'mock') {
    return JSON.stringify({ count: mockCfg.count, topic: mockCfg.topic })
  }
  if (form.sourceType === 'api') {
    return JSON.stringify({ ...apiCfg })
  }
  return JSON.stringify({ ...webCfg })
}

async function handleSave() {
  await formRef.value.validate()
  if (form.sourceType !== 'mock' && !form.sourceUrl.trim()) {
    ElMessage.warning('请填写来源地址')
    return
  }
  saving.value = true
  try {
    const payload = {
      taskName: form.taskName,
      sourceType: form.sourceType,
      sourceUrl: form.sourceType === 'mock' ? null : form.sourceUrl,
      cronExpr: form.cronExpr || null,
      crawlConfig: buildConfig(),
      kbId: form.kbId,
      status: form.status
    }
    if (form.id) {
      await updateTask(form.id, payload)
      ElMessage.success('已保存')
    } else {
      await createTask(payload)
      ElMessage.success('已新增')
    }
    dialogVisible.value = false
    loadRows()
  } finally {
    saving.value = false
  }
}

async function handleRun(row) {
  await runTask(row.id)
  ElMessage.success('已提交执行，几秒后看「上次结果」')
  loadRows(true)
}

async function handleDelete(row) {
  await ElMessageBox.confirm(`确定删除任务「${row.taskName}」吗？`, '提示', { type: 'warning' })
  await deleteTask(row.id)
  ElMessage.success('已删除')
  loadRows()
}

async function openLogs(row) {
  currentTask.value = row
  logQuery.pageNum = 1
  logVisible.value = true
  await loadLogs()
}

async function loadLogs() {
  logLoading.value = true
  try {
    const res = await getTaskLogs(currentTask.value.id, { ...logQuery })
    logRows.value = res.data.records
    logTotal.value = res.data.total
  } finally {
    logLoading.value = false
  }
}

function handleLogPageChange(page) {
  logQuery.pageNum = page
  loadLogs()
}

onMounted(() => {
  loadRows()
  loadKbOptions()
  // 3 秒轮询：采集是异步的，页面要能自己看到 run_status 变化
  pollTimer = setInterval(() => {
    if (rows.value.some((r) => r.runStatus === 1)) {
      loadRows(true)
    }
  }, 3000)
})

onBeforeUnmount(() => {
  if (pollTimer) clearInterval(pollTimer)
})
</script>

<style scoped>
.page { display: flex; flex-direction: column; gap: 12px; }
.toolbar-row { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.filters { display: flex; gap: 10px; flex-wrap: wrap; }
.muted { color: #909399; }
.danger { color: #f56c6c; }
.mono { font-family: Consolas, Monaco, monospace; font-size: 12px; }
.stat { font-size: 12px; color: #606266; }
.hint { margin-left: 10px; font-size: 12px; color: #909399; }
.tip { font-size: 12px; color: #909399; line-height: 1.4; }
.pager { margin-top: 12px; display: flex; justify-content: flex-end; }
</style>
