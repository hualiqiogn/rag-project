<template>
  <div class="page">
    <!-- 顶部：返回 + 当前库名 + 搜索 + 上传 -->
    <el-card shadow="never" class="toolbar">
      <div class="toolbar-row">
        <div class="left">
          <el-button :icon="ArrowLeft" @click="goBack">返回知识库列表</el-button>
          <span class="kb-title">{{ kbName }}</span>
        </div>
        <!-- 上传是写操作，权限点独立于查看（kb:doc:upload，菜单 200301）：
             没有这个权限的人看不到按钮，而不是点了再报 403。
             按钮只负责打开弹窗，真正发请求在用户点「开始上传」之后 -->
        <el-button v-if="userStore.hasPerm('kb:doc:upload')"
                   type="primary" :icon="Upload" @click="openUploadDialog">上传文档</el-button>
      </div>
      <div class="filters">
        <el-input v-model="query.docName" placeholder="搜索文档名称" clearable style="width: 240px"
                  :prefix-icon="Search" @keyup.enter="handleSearch" @clear="handleSearch" />
        <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 150px"
                   @change="handleSearch">
          <el-option label="全部" :value="null" />
          <el-option v-for="item in statusOptions" :key="item.value"
                     :label="item.label" :value="item.value" />
        </el-select>
        <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
        <el-button :icon="Refresh" @click="handleReset">重置</el-button>
      </div>
    </el-card>

    <!-- 列表 -->
    <el-card shadow="never" class="table-card">
      <el-table v-loading="loading" :data="rows" stripe border style="width: 100%">
        <el-table-column prop="id" label="ID" width="80" align="center" />
        <el-table-column prop="docName" label="文档名称" min-width="240" show-overflow-tooltip />
        <el-table-column label="类型" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.docType" size="small" effect="plain">{{ row.docType }}</el-tag>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="大小" width="110" align="right">
          <template #default="{ row }">
            <span class="mono">{{ formatSize(row.fileSize) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="分块数" width="90" align="center">
          <template #default="{ row }">{{ row.chunkCount || 0 }}</template>
        </el-table-column>
        <el-table-column label="来源" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="row.sourceType === 2 ? 'warning' : 'info'" size="small">
              {{ row.sourceType === 2 ? '采集入库' : '本地上传' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="150" align="center">
          <template #default="{ row }">
            <!-- 处理中（1/2/3）画进度条：解析/向量化可能几十秒，只给一个 tag
                 用户会以为卡住了。百分比是阶段权重，来自后端枚举，不是前端估算 -->
            <el-progress v-if="isRunning(row)"
                         :percentage="progressOf(row)" :stroke-width="12"
                         :status="progressStatus(row)" />
            <el-tag v-else :type="statusTag(currentStatus(row))" size="small">
              {{ statusLabel(currentStatus(row)) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="170" />
        <el-table-column label="操作" width="220" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            <!-- 入库是写操作，权限点沿用菜单里已有的「重建索引」kb:doc:reindex（200303） -->
            <el-button v-if="userStore.hasPerm('kb:doc:reindex') && currentStatus(row) === 0"
                       link type="primary" @click="handleIndex(row)">入库</el-button>
            <el-button v-if="userStore.hasPerm('kb:doc:reindex') && currentStatus(row) === 5"
                       link type="warning" @click="handleRetry(row)">重试</el-button>
            <el-button v-if="(row.chunkCount || 0) > 0 || currentStatus(row) === 4"
                       link type="primary" @click="openChunks(row)">分块</el-button>
          </template>
        </el-table-column>

        <template #empty>
          <el-empty description="该知识库下还没有文档" />
        </template>
      </el-table>

      <el-pagination class="pager" background layout="total, sizes, prev, pager, next"
                     :total="total" :current-page="query.pageNum" :page-size="query.pageSize"
                     :page-sizes="[10, 20, 50]"
                     @current-change="handlePageChange" @size-change="handleSizeChange" />
    </el-card>

    <!-- 详情抽屉：不新增路由，避免"详情页"成为第二个需要鉴权、需要面包屑的页面 -->
    <el-drawer v-model="detailVisible" title="文档详情" size="620px">
      <el-descriptions v-if="detail" :column="1" border>
        <el-descriptions-item label="ID">{{ detail.id }}</el-descriptions-item>
        <el-descriptions-item label="文档名称">{{ detail.docName }}</el-descriptions-item>
        <el-descriptions-item label="所属知识库">
          {{ detail.kbName || `#${detail.kbId}` }}
        </el-descriptions-item>
        <el-descriptions-item label="类型">{{ detail.docType || '—' }}</el-descriptions-item>
        <el-descriptions-item label="大小">{{ formatSize(detail.fileSize) }}</el-descriptions-item>
        <el-descriptions-item label="文件 MD5">
          <span class="mono">{{ detail.fileMd5 || '—' }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="页数">{{ detail.pageCount ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="statusTag(detail.status)" size="small">{{ statusLabel(detail.status) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="分块数">{{ detail.chunkCount || 0 }}</el-descriptions-item>
        <el-descriptions-item label="来源">
          {{ detail.sourceType === 2 ? '采集入库' : '本地上传' }}
        </el-descriptions-item>
        <el-descriptions-item v-if="detail.sourceType === 2 && detail.sourceUrl" label="来源地址">
          <a :href="detail.sourceUrl" target="_blank" rel="noopener" class="link">
            {{ detail.sourceUrl }}
          </a>
        </el-descriptions-item>
        <el-descriptions-item label="创建人">{{ detail.createBy ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="创建时间">{{ detail.createTime || '—' }}</el-descriptions-item>
        <el-descriptions-item label="更新时间">{{ detail.updateTime || '—' }}</el-descriptions-item>
      </el-descriptions>

      <!-- 失败原因只在 status=5 时出现：其他状态显示一个空框，反而让人怀疑是不是少了信息 -->
      <el-alert v-if="detail && detail.status === 5 && detail.errorMsg"
                class="error-box" type="error" :closable="false"
                title="失败原因" :description="detail.errorMsg" show-icon />
    </el-drawer>

    <!-- 分块抽屉：不新增路由，和详情一样是"当前页的补充视图"。
         内容按块序号升序，用 pre-wrap 保留换行——块是原文切片，压成一行就看不出边界了 -->
    <el-drawer v-model="chunkVisible" :title="chunkTitle" size="680px">
      <div v-loading="chunkLoading" class="chunk-wrap">
        <el-empty v-if="!chunkLoading && chunkList.length === 0"
                  description="该文档还没有分块，先点「入库」" />
        <div v-for="chunk in chunkList" :key="chunk.id" class="chunk-item">
          <div class="chunk-head">
            <span class="chunk-index">#{{ chunk.chunkIndex }}</span>
            <span class="chunk-meta">{{ chunk.contentLength || 0 }} 字符</span>
            <el-tag v-if="chunk.enabled === 0" size="small" type="info">不参与检索</el-tag>
          </div>
          <div class="chunk-body">{{ chunk.content }}</div>
        </div>
      </div>
    </el-drawer>

    <!-- 上传弹窗：拖拽选择 + 手动触发（点「开始上传」才发请求）+ 进度条。
         上传中禁掉一切关闭途径（show-close / ESC / 点遮罩）：进度中途丢了，
         用户会以为失败，而文件可能已经在对象存储里了 -->
    <el-dialog v-model="uploadVisible" title="上传文档" width="540px"
               :close-on-click-modal="false" :close-on-press-escape="!uploading"
               :show-close="!uploading" :before-close="handleUploadClose">
      <el-upload drag class="upload-drag"
                 :auto-upload="false" :limit="1"
                 accept=".pdf,.docx,.md,.txt,.html"
                 v-model:file-list="fileList"
                 :on-change="handleFileChange" :on-exceed="handleExceed">
        <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
        <div class="el-upload__text">拖拽文件到此处，或 <em>点击选择</em></div>
        <template #tip>
          <div class="el-upload__tip">
            仅支持 {{ ALLOWED_EXT.join(' / ') }}，单个不超过 {{ MAX_SIZE_MB }}MB（与后端白名单一致）
          </div>
        </template>
      </el-upload>
      <!-- 百分比来自 axios 的 onUploadProgress，不是装样子：50MB 在内网也要几秒，
           没有进度条用户会连点按钮 -->
      <el-progress v-if="uploading" :percentage="uploadPercent" class="upload-progress" />
      <template #footer>
        <el-button :disabled="uploading" @click="uploadVisible = false">取消</el-button>
        <el-button type="primary" :loading="uploading" :disabled="!pickedFile" @click="startUpload">
          {{ uploading ? '上传中…' : '开始上传' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft, Refresh, Search, Upload, UploadFilled } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'
import {
  getDocChunks,
  getDocProgress,
  getDocumentDetail,
  getDocumentPage,
  retryDocIndex,
  startDocIndex,
  uploadDocument
} from '../../api/document'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

/**
 * 状态下拉必须列全 6 个：只做 0/1 的话，"失败"的文档永远筛不出来，
 * 而失败恰恰是最需要被看到的那一类。
 */
const statusOptions = [
  { value: 0, label: '待处理' },
  { value: 1, label: '解析中' },
  { value: 2, label: '清洗分块中' },
  { value: 3, label: '向量化中' },
  { value: 4, label: '完成' },
  { value: 5, label: '失败' }
]

const STATUS_MAP = {
  0: { label: '待处理', tag: 'info' },
  1: { label: '解析中', tag: 'warning' },
  2: { label: '清洗分块中', tag: 'warning' },
  3: { label: '向量化中', tag: 'warning' },
  4: { label: '完成', tag: 'success' },
  5: { label: '失败', tag: 'danger' }
}

/**
 * 上传前校验的白名单与上限，必须和后端口径一致：
 * 白名单 = Nacos rag.ingest.allowed-ext，大小上限 = spring.servlet.multipart.max-file-size。
 * 只在前端拦一遍是不够的（curl 可以绕过前端），只靠后端拦体验又差，
 * 两边都做，前端负责"早点说人话"，后端负责"最终说了算"。
 */
const ALLOWED_EXT = ['pdf', 'docx', 'md', 'txt', 'html']
const MAX_SIZE_MB = 50

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const uploading = ref(false)

const uploadVisible = ref(false)
const fileList = ref([])
const pickedFile = ref(null)
const uploadPercent = ref(0)

const query = reactive({ pageNum: 1, pageSize: 10, docName: '', status: null })

const detailVisible = ref(false)
const detail = ref(null)

/**
 * 进度缓存：id -> { status, statusName, progress, chunkCount, errorMsg }
 *
 * 为什么要单独一张表而不是直接改 rows：列表行来自分页接口（一次 10 条，
 * 带 docName/kbName 这些重字段），轮询只查四个轻字段。把进度合并进一张旁路表，
 * 行的展示字段和"会变的状态"就分开了，翻页、筛选也不会互相覆盖。
 */
const progressMap = reactive({})

/** 轮询间隔：2 秒。状态是阶段级（不是 1% 实时），再快只是白烧请求 */
const POLL_INTERVAL = 2000
let pollTimer = null

const chunkVisible = ref(false)
const chunkLoading = ref(false)
const chunkList = ref([])
const chunkDocName = ref('')

const chunkTitle = computed(() => (chunkDocName.value ? `分块预览：${chunkDocName.value}` : '分块预览'))

/** 当前真实状态：进度表里有就以它为准（比列表行新） */
function currentStatus(row) {
  const progress = progressMap[row.id]
  return progress && progress.status !== undefined ? progress.status : row.status
}

/** 处理中：1 解析 / 2 清洗分块 / 3 向量化 */
function isRunning(row) {
  const status = currentStatus(row)
  return status === 1 || status === 2 || status === 3
}

/** 阶段进度权重，来自后端枚举；缓存里没有时按状态兜底，避免进度条闪 0 */
function progressOf(row) {
  const progress = progressMap[row.id]
  if (progress && progress.progress !== undefined) return progress.progress
  return { 1: 15, 2: 45, 3: 80 }[currentStatus(row)] || 0
}

/** 进度条颜色：向量化阶段给 warning，其余走默认蓝色 */
function progressStatus(row) {
  return currentStatus(row) === 3 ? 'warning' : ''
}

// 库标识走 query 而不是 path 动态段：AdminLayout 的侧边栏高亮和面包屑
// 都按 route.path 精确匹配，动态段会让两者同时失效
const kbId = computed(() => {
  const raw = route.query.kbId
  return raw === undefined || raw === null || raw === '' ? null : Number(raw)
})

// 库名优先用跳转时带的 query.kbName，F5 之后它还在 URL 里；
// 其次用列表第一条记录里的 kbName；最后退化成一个可读的占位
const kbName = computed(() => {
  if (route.query.kbName) return route.query.kbName
  const first = rows.value.find((r) => r.kbName)
  return first ? first.kbName : `知识库 #${kbId.value ?? '-'}`
})

const statusLabel = (v) => STATUS_MAP[v]?.label || '未知'
const statusTag = (v) => STATUS_MAP[v]?.tag || 'info'

/** 字节转 KB / MB：后端只给原始字节，格式化属于展示层 */
function formatSize(bytes) {
  if (bytes === null || bytes === undefined) return '—'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`
}

/**
 * 选文件的统一校验（拖拽和点击选择、超限替换都走这一个）
 *
 * 扩展名判断和后端 extractExt 保持同一套规则：点在第 0 位（.gitignore）
 * 或末尾是点，都算"没有扩展名"，不能把文件名本体当类型。
 * 前端这份名单只是体验（早点说人话），curl 绕过前端由后端白名单兜底。
 *
 * @param file 原始 File 对象
 * @return true 通过校验
 */
function validatePicked(file) {
  const name = file?.name || ''
  const dot = name.lastIndexOf('.')
  const ext = dot > 0 && dot < name.length - 1 ? name.slice(dot + 1).toLowerCase() : ''
  if (!ALLOWED_EXT.includes(ext)) {
    ElMessage.error(`不支持的文件类型：${ext || '无扩展名'}，仅支持 ${ALLOWED_EXT.join(' / ')}`)
    return false
  }
  if (file.size > MAX_SIZE_MB * 1024 * 1024) {
    ElMessage.error(`文件超过 ${MAX_SIZE_MB}MB 上限`)
    return false
  }
  return true
}

function openUploadDialog() {
  fileList.value = []
  pickedFile.value = null
  uploadPercent.value = 0
  uploadVisible.value = true
}

/**
 * on-change：拖拽 / 点击选择文件时触发。
 * 校验不过就把刚选的清掉——limit=1 的列表里留一个非法文件，
 * 「开始上传」按钮会一直亮着误导用户
 */
function handleFileChange(uploadFile) {
  if (!validatePicked(uploadFile.raw)) {
    fileList.value = []
    pickedFile.value = null
    return
  }
  pickedFile.value = uploadFile.raw
}

/** limit=1 下再次选择：直接替换成新文件，而不是报"最多选 1 个"逼用户先删再选 */
function handleExceed(files) {
  const raw = files[0]
  if (!validatePicked(raw)) {
    return
  }
  fileList.value = [{ name: raw.name, raw }]
  pickedFile.value = raw
}

/** axios 进度回调：把字节数换算成百分比喂给 el-progress */
function onUploadProgress(e) {
  if (e.total) {
    uploadPercent.value = Math.round((e.loaded / e.total) * 100)
  }
}

/**
 * 真正发起上传（点「开始上传」之后）
 *
 * dedup=true 是秒传：文件此前已存在，提示语要说清"没传重复的"。
 * 失败提示不用在这里写：request.js 的响应拦截器已经统一弹过错误了，
 * 这里只保证弹窗不关、已选文件保留，用户可以直接点重试。
 */
async function startUpload() {
  if (!pickedFile.value) {
    return
  }
  uploading.value = true
  uploadPercent.value = 0
  try {
    const res = await uploadDocument(kbId.value, pickedFile.value, onUploadProgress)
    const doc = res.data
    if (doc.dedup) {
      ElMessage.warning('文件已存在，秒传成功')
    } else {
      ElMessage.success(`上传成功：${doc.docName}`)
    }
    uploadVisible.value = false
    fileList.value = []
    pickedFile.value = null
    query.pageNum = 1
    await loadRows()
  } finally {
    uploading.value = false
  }
}

/** 上传中拦截一切关闭动作（右上角叉、ESC 之外还剩的 before-close 通道） */
function handleUploadClose(done) {
  if (uploading.value) {
    ElMessage.warning('文件上传中，请等待完成后再关闭')
    return
  }
  done()
}

async function loadRows() {
  if (kbId.value === null) return
  loading.value = true
  try {
    const res = await getDocumentPage({
      kbId: kbId.value,
      docName: query.docName || null,
      status: query.status,
      pageNum: query.pageNum,
      pageSize: query.pageSize
    })
    rows.value = res.data.records
    total.value = res.data.total
    // 进页面/翻页后若本页已有处理中的文档（比如刷新了页面），立刻恢复轮询，
    // 否则用户 F5 回来会看到进度条永远停在打开页面时的那一刻
    syncPolling()
  } finally {
    loading.value = false
  }
}

/**
 * 触发入库
 *
 * 接口立即返回（任务入队），这里只把本行状态乐观地置为「解析中」并启动轮询——
 * 等服务端第一次回真实状态，避免用户点完看到"待处理"以为没生效
 */
async function handleIndex(row) {
  await startDocIndex(row.id)
  ElMessage.success('已提交入库，正在处理')
  progressMap[row.id] = { id: row.id, status: 1, statusName: '解析中', progress: 15 }
  startPolling()
}

/**
 * 重试：先重置失败态为待处理（清 error_msg 与残留块），再立刻重新入队
 *
 * 两步在同一个按钮里完成，是因为对用户来说"重试"就是一个动作；
 * 接口拆成两个是为了让"重置"本身可被单独复用（比如批量重置）
 */
async function handleRetry(row) {
  await retryDocIndex(row.id)
  await startDocIndex(row.id)
  ElMessage.success('已重新入队')
  progressMap[row.id] = { id: row.id, status: 1, statusName: '解析中', progress: 15 }
  startPolling()
}

/** 判断本页是否还有处理中的文档（含刚点完入库的行） */
function hasRunningRow() {
  return rows.value.some((row) => {
    const status = currentStatus(row)
    return status === 1 || status === 2 || status === 3
  })
}

/** 按需启动轮询：没有处理中的行就不开定时器，避免空转 */
function syncPolling() {
  if (hasRunningRow()) {
    startPolling()
  } else {
    stopPolling()
  }
}

function startPolling() {
  if (pollTimer) return
  pollTimer = setInterval(pollProgress, POLL_INTERVAL)
}

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

/**
 * 一轮进度查询
 *
 * 只查当前页的 id（10~50 条），响应四个字段。状态由"处理中"变成终态时弹一次提示
 * 并刷新整页——chunkCount、errorMsg 这些是列表行的字段，光靠进度表补不齐
 */
async function pollProgress() {
  const ids = rows.value.map((row) => row.id)
  if (ids.length === 0) {
    stopPolling()
    return
  }
  let res
  try {
    res = await getDocProgress(ids)
  } catch (e) {
    // 轮询失败不弹错（拦截器已提示过一次），停掉定时器避免每 2 秒刷屏
    stopPolling()
    return
  }
  const list = res.data || []
  let stillRunning = false
  for (const progress of list) {
    const previous = progressMap[progress.id]
    const wasRunning = previous && [1, 2, 3].includes(previous.status)
    progressMap[progress.id] = progress
    if ([1, 2, 3].includes(progress.status)) {
      stillRunning = true
    } else if (wasRunning) {
      const row = rows.value.find((item) => item.id === progress.id)
      const name = row ? row.docName : `#${progress.id}`
      if (progress.status === 4) {
        ElMessage.success(`${name} 入库完成，共 ${progress.chunkCount || 0} 块`)
      } else if (progress.status === 5) {
        ElMessage.error(`${name} 入库失败：${progress.errorMsg || '未知原因'}`)
      }
      // 终态后整页重载一次，让 chunkCount / status 与后端对齐
      loadRows()
    }
  }
  if (!stillRunning) {
    stopPolling()
  }
}

/** 打开分块抽屉：按需加载，不在列表接口里塞块数据 */
async function openChunks(row) {
  chunkDocName.value = row.docName
  chunkList.value = []
  chunkVisible.value = true
  chunkLoading.value = true
  try {
    const res = await getDocChunks(row.id)
    chunkList.value = res.data || []
  } finally {
    chunkLoading.value = false
  }
}

function handleSearch() {
  query.pageNum = 1
  loadRows()
}

function handleReset() {
  query.docName = ''
  query.status = null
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

function goBack() {
  router.push('/admin/kb')
}

async function openDetail(row) {
  // 列表里已经有大部分字段，仍然走一次详情接口：
  // 列表是"摘要视图"，详情是"完整契约"，两者字段会各自演进，不该互相依赖
  const res = await getDocumentDetail(row.id)
  detail.value = res.data
  detailVisible.value = true
}

onMounted(() => {
  if (kbId.value === null) {
    ElMessage.warning('缺少知识库参数，已返回知识库列表')
    router.replace('/admin/kb')
    return
  }
  loadRows()
})

// 离开页面必须清掉定时器：组件销毁后定时器还在跑的话，
// 会继续发请求（token 可能已刷/已失效），而且 Vue 会报"更新已卸载组件"
onUnmounted(() => {
  stopPolling()
})
</script>

<style scoped>
.page { display: flex; flex-direction: column; gap: 12px; }
.toolbar-row { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.toolbar .filters { display: flex; gap: 10px; flex-wrap: wrap; margin-top: 12px; }
.left { display: flex; align-items: center; gap: 12px; }
.uploader { display: inline-block; }
.upload-drag { width: 100%; }
.upload-progress { margin-top: 14px; }
.chunk-wrap { display: flex; flex-direction: column; gap: 12px; min-height: 120px; }
.chunk-item { border: 1px solid #ebeef5; border-radius: 6px; padding: 10px 12px; background: #fafafa; }
.chunk-head { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; }
.chunk-index { font-family: Consolas, Monaco, monospace; font-weight: 600; color: #409eff; }
.chunk-meta { font-size: 12px; color: #909399; }
/* 块是原文切片，必须保留换行：压成一行就看不出分块边界了 */
.chunk-body { white-space: pre-wrap; word-break: break-word; font-size: 13px; line-height: 1.7; color: #303133; }
.kb-title { font-size: 15px; font-weight: 600; color: #303133; }
.muted { color: #909399; }
.mono { font-family: Consolas, Monaco, monospace; font-size: 12px; }
.link { color: #409eff; word-break: break-all; }
.pager { margin-top: 12px; display: flex; justify-content: flex-end; }
.error-box { margin-top: 16px; }
</style>
