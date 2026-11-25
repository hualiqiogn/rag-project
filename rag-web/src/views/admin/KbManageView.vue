<template>
  <div class="page">
    <!-- 工具条 -->
    <el-card shadow="never" class="toolbar">
      <div class="toolbar-row">
        <div class="filters">
          <el-input v-model="query.keyword" placeholder="搜索名称 / 编码" clearable style="width: 220px"
                    :prefix-icon="Search" @keyup.enter="handleSearch" @clear="handleSearch" />
          <el-select v-model="query.status" placeholder="状态" clearable style="width: 130px"
                     @change="handleSearch">
            <el-option label="正常" :value="0" />
            <el-option label="停用" :value="1" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
        <div class="actions">
          <el-button v-if="userStore.hasPerm('kb:kb:add')" type="primary" :icon="Plus"
                     @click="openDialog()">新增知识库</el-button>
        </div>
      </div>
    </el-card>

    <!-- 列表 -->
    <el-card shadow="never" class="table-card">
      <el-table v-loading="loading" :data="rows" stripe border style="width: 100%">
        <el-table-column prop="kbName" label="知识库名称" min-width="160" show-overflow-tooltip />
        <el-table-column label="编码" width="150" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="mono">{{ row.kbCode }}</span>
          </template>
        </el-table-column>
        <el-table-column label="向量模型" width="190" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="mono">{{ row.embeddingModel }}</span>
            <span class="muted"> · {{ row.dimension }}维</span>
          </template>
        </el-table-column>
        <el-table-column label="分块策略" width="130" align="center">
          <template #default="{ row }">
            <span class="stat">{{ row.chunkSize }} / 重叠 {{ row.chunkOverlap }}</span>
          </template>
        </el-table-column>
        <el-table-column label="数据量" width="130" align="center">
          <template #default="{ row }">
            <span class="stat">{{ row.docCount || 0 }} 篇 · {{ row.chunkCount || 0 }} 块</span>
          </template>
        </el-table-column>
        <el-table-column prop="description" label="描述" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.description">{{ row.description }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 0 ? 'success' : 'info'" size="small">
              {{ row.status === 0 ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="170" />
        <el-table-column label="操作" width="200" align="center" fixed="right">
          <template #default="{ row }">
            <el-button v-if="userStore.hasPerm('kb:doc:list')" link type="primary"
                       @click="openDocs(row)">文档</el-button>
            <el-button v-if="userStore.hasPerm('kb:kb:edit')" link type="primary"
                       @click="openDialog(row)">编辑</el-button>
            <el-button v-if="userStore.hasPerm('kb:kb:remove')" link type="danger"
                       @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination class="pager" background layout="total, sizes, prev, pager, next"
                     :total="total" :current-page="query.pageNum" :page-size="query.pageSize"
                     :page-sizes="[10, 20, 50]"
                     @current-change="handlePageChange" @size-change="handleSizeChange" />
    </el-card>

    <!-- 新增 / 编辑 -->
    <el-dialog v-model="dialogVisible" :title="form.id ? '编辑知识库' : '新增知识库'" width="660px"
               @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item label="知识库名称" prop="kbName">
          <el-input v-model="form.kbName" maxlength="100" show-word-limit
                    placeholder="如：医疗文献库" />
        </el-form-item>

        <el-form-item label="知识库编码" prop="kbCode">
          <el-input v-model="form.kbCode" maxlength="50" :disabled="!!form.id"
                    placeholder="如：medical_lib" />
          <div class="tip">
            小写字母开头，2~50 位小写字母/数字/下划线。
            <template v-if="form.id">编码是检索接口的引用标识，创建后不可修改。</template>
            <template v-else>建议用英文，创建后不可修改。</template>
          </div>
        </el-form-item>

        <el-form-item label="描述">
          <el-input v-model="form.description" type="textarea" :rows="2" maxlength="1000"
                    placeholder="这个库存什么、给谁用，可选" />
        </el-form-item>

        <el-form-item label="向量模型">
          <el-input v-model="form.embeddingModel" :disabled="!!form.id"
                    placeholder="text-embedding-v4" />
          <div class="tip">
            更换模型会让已入库的向量维度对不上，只能新建知识库重新灌数据，所以创建后锁定。
          </div>
        </el-form-item>

        <el-form-item label="向量维度">
          <el-input-number v-model="form.dimension" :min="128" :max="4096" :step="128"
                           :disabled="!!form.id" />
          <span class="hint">与模型匹配，默认 1024</span>
        </el-form-item>

        <el-form-item label="分块大小" prop="chunkSize">
          <el-input-number v-model="form.chunkSize" :min="100" :max="2000" :step="50" />
          <span class="hint">字符数，100~2000</span>
        </el-form-item>

        <el-form-item label="分块重叠" prop="chunkOverlap">
          <el-input-number v-model="form.chunkOverlap" :min="0" :max="Math.floor(form.chunkSize / 2)"
                           :step="10" />
          <span class="hint">不超过分块大小的一半</span>
        </el-form-item>

        <el-form-item label="状态">
          <el-switch v-model="form.status" :active-value="0" :inactive-value="1" />
          <span class="hint">停用后不在采集任务的知识库下拉中出现</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'
import { createKb, deleteKb, getKbPage, updateKb } from '../../api/kb'

const router = useRouter()
const userStore = useUserStore()

const loading = ref(false)
const saving = ref(false)
const rows = ref([])
const total = ref(0)

// status 用 null 表示"全部"：0 是有效值，不能被当成"没选"
const query = reactive({ pageNum: 1, pageSize: 10, keyword: '', status: null })

const dialogVisible = ref(false)
const formRef = ref()
const form = reactive({
  id: null,
  kbName: '',
  kbCode: '',
  description: '',
  embeddingModel: 'text-embedding-v4',
  dimension: 1024,
  chunkSize: 500,
  chunkOverlap: 50,
  status: 0
})

/** 与后端 Service 里的 checkChunkRule 保持一致：前端先拦一次，少一次无谓请求 */
function validateOverlap(rule, value, callback) {
  if (value == null) {
    return callback(new Error('请输入分块重叠'))
  }
  const max = Math.floor(form.chunkSize / 2)
  if (value > max) {
    return callback(new Error(`不能超过分块大小的一半（当前最多 ${max}）`))
  }
  callback()
}

const rules = {
  kbName: [
    { required: true, message: '请输入知识库名称', trigger: 'blur' },
    { max: 100, message: '不能超过 100 字', trigger: 'blur' }
  ],
  kbCode: [
    { required: true, message: '请输入知识库编码', trigger: 'blur' },
    {
      pattern: /^[a-z][a-z0-9_]{1,49}$/,
      message: '小写字母开头，2~50 位小写字母/数字/下划线',
      trigger: 'blur'
    }
  ],
  chunkSize: [{ required: true, message: '请输入分块大小', trigger: 'change' }],
  chunkOverlap: [
    { required: true, message: '请输入分块重叠', trigger: 'change' },
    { validator: validateOverlap, trigger: 'change' }
  ]
}

async function loadRows() {
  loading.value = true
  try {
    const res = await getKbPage({ ...query })
    rows.value = res.data.records
    total.value = res.data.total
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  query.pageNum = 1
  loadRows()
}

function handleReset() {
  query.keyword = ''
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

function openDialog(row) {
  if (row) {
    form.id = row.id
    form.kbName = row.kbName
    form.kbCode = row.kbCode
    form.description = row.description || ''
    form.embeddingModel = row.embeddingModel
    form.dimension = row.dimension
    form.chunkSize = row.chunkSize
    form.chunkOverlap = row.chunkOverlap
    form.status = row.status
  }
  dialogVisible.value = true
}

function resetForm() {
  form.id = null
  form.kbName = ''
  form.kbCode = ''
  form.description = ''
  form.embeddingModel = 'text-embedding-v4'
  form.dimension = 1024
  form.chunkSize = 500
  form.chunkOverlap = 50
  form.status = 0
  formRef.value?.clearValidate()
}

async function handleSave() {
  await formRef.value.validate()
  saving.value = true
  try {
    const payload = {
      kbName: form.kbName,
      kbCode: form.kbCode,
      description: form.description || null,
      embeddingModel: form.embeddingModel,
      dimension: form.dimension,
      chunkSize: form.chunkSize,
      chunkOverlap: form.chunkOverlap,
      status: form.status
    }
    if (form.id) {
      // 编辑：id 放在请求体里，后端接口是 PUT /ingest/kb
      await updateKb({ ...payload, id: form.id })
      ElMessage.success('已保存')
    } else {
      await createKb(payload)
      ElMessage.success('已新增')
    }
    dialogVisible.value = false
    loadRows()
  } finally {
    saving.value = false
  }
}

/** 进入该知识库的文档列表：库标识走 query，kbName 一并带上，F5 后顶部标题不丢 */
function openDocs(row) {
  router.push({ path: '/admin/kb/doc', query: { kbId: row.id, kbName: row.kbName } })
}

async function handleDelete(row) {
  await ElMessageBox.confirm(
    `确定删除知识库「${row.kbName}」吗？库内还有文档时无法删除。`,
    '提示',
    { type: 'warning' }
  )
  // 后端在有文档时返回 409，request 拦截器会把提示弹出来，这里不再重复处理
  await deleteKb(row.id)
  ElMessage.success('已删除')
  loadRows()
}

onMounted(loadRows)
</script>

<style scoped>
.page { display: flex; flex-direction: column; gap: 12px; }
.toolbar-row { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.filters { display: flex; gap: 10px; flex-wrap: wrap; }
.muted { color: #909399; }
.mono { font-family: Consolas, Monaco, monospace; font-size: 12px; }
.stat { font-size: 12px; color: #606266; }
.hint { margin-left: 10px; font-size: 12px; color: #909399; }
.tip { font-size: 12px; color: #909399; line-height: 1.4; }
.pager { margin-top: 12px; display: flex; justify-content: flex-end; }
</style>
