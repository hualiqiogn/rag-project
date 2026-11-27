<template>
  <div class="chunk-manage">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <div>
            <span class="title">分块管理</span>
            <span class="subtitle">查看入库管线产出的分块，按文档维度浏览</span>
          </div>
          <el-button :icon="Refresh" @click="loadDocuments">刷新</el-button>
        </div>
      </template>

      <el-form :inline="true" class="filter">
        <el-form-item label="知识库">
          <el-select v-model="kbId" placeholder="请选择" clearable filterable style="width: 220px"
                     @change="loadDocuments">
            <el-option v-for="kb in knowledgeBases" :key="kb.id" :label="kb.kbName" :value="kb.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="文档名">
          <el-input v-model="query.docName" placeholder="模糊匹配" clearable @keyup.enter="loadDocuments" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="query.status" placeholder="全部" clearable style="width: 130px">
            <el-option v-for="s in statusOptions" :key="s.code" :label="s.name" :value="s.code" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="loadDocuments">查询</el-button>
        </el-form-item>
      </el-form>

      <el-table :data="documents" v-loading="loading" border size="small" row-key="id">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="docName" label="文档名称" min-width="180" show-overflow-tooltip />
        <el-table-column prop="chunkCount" label="分块数" width="90" align="center" />
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.status)" size="small">{{ statusName(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="上传时间" width="170" />
        <el-table-column label="操作" width="110" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" :disabled="!row.chunkCount"
                       @click="openChunks(row)">查看分块</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination class="pager" background layout="total, sizes, prev, pager, next"
                     :total="total" v-model:current-page="query.pageNum"
                     v-model:page-size="query.pageSize" :page-sizes="[10, 20, 50]"
                     @current-change="loadDocuments" @size-change="loadDocuments" />
    </el-card>

    <el-drawer v-model="drawerVisible" :title="`分块预览 - ${currentDoc.docName || ''}`" size="60%">
      <div class="drawer-head">
        <el-tag>共 {{ chunks.length }} 块</el-tag>
        <span class="hint">按原文顺序排列；向量不下发浏览器（1024 维约 10KB/块）</span>
      </div>
      <el-table :data="chunks" v-loading="chunkLoading" border size="small" row-key="id">
        <el-table-column prop="chunkIndex" label="序号" width="70" align="center" />
        <el-table-column prop="content" label="内容" min-width="360" show-overflow-tooltip />
        <el-table-column prop="contentLength" label="字数" width="80" align="center" />
        <el-table-column label="启用" width="75" align="center">
          <template #default="{ row }">
            <el-tag :type="row.enabled === 1 ? 'success' : 'info'" size="small">
              {{ row.enabled === 1 ? '是' : '否' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="元数据" width="90" align="center">
          <template #default="{ row }">
            <el-button link type="primary" :disabled="!row.metadata"
                       @click="showMetadata(row)">查看</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <el-dialog v-model="metaVisible" title="分块元数据" width="560px">
      <pre class="json-block">{{ metaText }}</pre>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import { getDocumentPage, getDocChunks } from '../../api/document'
import { getKbOptions } from '../../api/kb'

const loading = ref(false)
const documents = ref([])
const total = ref(0)
const knowledgeBases = ref([])
const kbId = ref(null)

const statusOptions = [
  { code: 0, name: '待处理' },
  { code: 1, name: '解析中' },
  { code: 2, name: '清洗/分块中' },
  { code: 3, name: '向量化中' },
  { code: 4, name: '完成' },
  { code: 5, name: '失败' }
]
const statusName = (code) => statusOptions.find((s) => s.code === code)?.name || '未知'
const statusTagType = (code) => ({ 4: 'success', 5: 'danger', 0: 'info' }[code] || 'warning')

const query = reactive({ pageNum: 1, pageSize: 10, docName: '', status: null })

const drawerVisible = ref(false)
const chunkLoading = ref(false)
const chunks = ref([])
const currentDoc = ref({})
const metaVisible = ref(false)
const metaText = ref('')

async function loadKnowledgeBases() {
  try {
    const res = await getKbOptions()
    knowledgeBases.value = res.data || []
  } catch (e) {
    ElMessage.error('加载知识库失败：' + (e.message || '未知错误'))
  }
}

async function loadDocuments() {
  if (!kbId.value) {
    documents.value = []
    total.value = 0
    return
  }
  loading.value = true
  try {
    const res = await getDocumentPage({
      kbId: kbId.value,
      docName: query.docName || undefined,
      status: query.status ?? undefined,
      pageNum: query.pageNum,
      pageSize: query.pageSize
    })
    documents.value = res.data.records || []
    total.value = Number(res.data.total || 0)
  } catch (e) {
    ElMessage.error('加载文档失败：' + (e.message || '未知错误'))
  } finally {
    loading.value = false
  }
}

async function openChunks(doc) {
  currentDoc.value = doc
  drawerVisible.value = true
  chunkLoading.value = true
  try {
    const res = await getDocChunks(doc.id)
    chunks.value = res.data || []
  } catch (e) {
    ElMessage.error('加载分块失败：' + (e.message || '未知错误'))
    chunks.value = []
  } finally {
    chunkLoading.value = false
  }
}

function showMetadata(row) {
  try {
    metaText.value = JSON.stringify(JSON.parse(row.metadata), null, 2)
  } catch {
    metaText.value = row.metadata
  }
  metaVisible.value = true
}

onMounted(async () => {
  await loadKnowledgeBases()
  if (knowledgeBases.value.length) {
    kbId.value = knowledgeBases.value[0].id
  }
  await loadDocuments()
})
</script>

<style scoped>
.card-header { display: flex; align-items: center; justify-content: space-between; }
.title { font-size: 16px; font-weight: 600; }
.subtitle { margin-left: 12px; color: #909399; font-size: 12px; }
.filter { margin-bottom: 8px; }
.pager { margin-top: 14px; justify-content: flex-end; }
.drawer-head { display: flex; align-items: center; gap: 12px; margin-bottom: 12px; }
.hint { color: #909399; font-size: 12px; }
.json-block { max-height: 60vh; overflow: auto; padding: 12px; background: #f5f7fa; font-size: 12px; }
</style>
