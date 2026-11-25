<template>
  <div class="page">
    <!-- 工具条 -->
    <el-card shadow="never" class="toolbar">
      <div class="toolbar-row">
        <div class="filters">
          <el-input v-model="query.keyword" placeholder="搜索公告标题" clearable style="width: 220px"
                    :prefix-icon="Search" @keyup.enter="handleSearch" @clear="handleSearch" />
          <el-select v-model="query.noticeType" placeholder="类型" clearable style="width: 120px"
                     @change="handleSearch">
            <el-option v-for="t in noticeTypes" :key="t.itemValue" :label="t.itemLabel" :value="Number(t.itemValue)" />
          </el-select>
          <el-select v-model="query.publishStatus" placeholder="状态" clearable style="width: 120px"
                     @change="handleSearch">
            <el-option label="草稿" :value="0" />
            <el-option label="已发布" :value="1" />
            <el-option label="已下线" :value="2" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
        <div class="actions">
          <el-button v-if="userStore.hasPerm('sys:notice:add')" type="primary" :icon="Plus" @click="openDialog()">
            新增公告
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 列表 -->
    <el-card shadow="never" class="table-card">
      <el-table v-loading="loading" :data="rows" stripe border style="width: 100%">
        <el-table-column label="标题" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            <el-tag v-if="row.isTop === 1" type="danger" size="small" effect="dark" class="mr6">置顶</el-tag>
            <span>{{ row.noticeTitle }}</span>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="typeTag(row.noticeType)" size="small">{{ typeLabel(row.noticeType) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.publishStatus)" size="small">{{ statusLabel(row.publishStatus) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="publisherName" label="发布人" width="110" align="center">
          <template #default="{ row }">{{ row.publisherName || '—' }}</template>
        </el-table-column>
        <el-table-column label="发布时间" width="170">
          <template #default="{ row }">{{ row.publishTime || '—' }}</template>
        </el-table-column>
        <el-table-column label="有效期" width="180">
          <template #default="{ row }">
            <span v-if="!row.startTime && !row.endTime" class="muted">永久</span>
            <span v-else class="small">{{ row.startTime || '不限' }} ~ {{ row.endTime || '不限' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="viewCount" label="浏览" width="80" align="center" />
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button v-if="userStore.hasPerm('sys:notice:edit')" link type="primary"
                       @click="openDialog(row)">编辑</el-button>
            <!-- 发布/下线是独立动作，不是编辑表单里的一个下拉 -->
            <el-button v-if="row.publishStatus !== 1 && userStore.hasPerm('sys:notice:publish')"
                       link type="success" @click="handleStatus(row, 1)">发布</el-button>
            <el-button v-if="row.publishStatus === 1 && userStore.hasPerm('sys:notice:publish')"
                       link type="warning" @click="handleStatus(row, 2)">下线</el-button>
            <el-button v-if="userStore.hasPerm('sys:notice:remove')" link type="danger"
                       @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination v-model:current-page="query.pageNum" v-model:page-size="query.pageSize"
                       :total="total" :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next, jumper"
                       @size-change="load" @current-change="load" />
      </div>
    </el-card>

    <!-- 新增 / 编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑公告' : '新增公告'" width="640px" destroy-on-close>
      <el-alert v-if="editingPublished" type="warning" :closable="false" show-icon class="mb12"
                title="该公告已发布，保存后前台立即生效" />
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="标题" prop="noticeTitle">
          <el-input v-model="form.noticeTitle" maxlength="100" show-word-limit placeholder="一句话说清是什么事" />
        </el-form-item>
        <el-form-item label="类型" prop="noticeType">
          <el-select v-model="form.noticeType" style="width: 100%">
            <el-option v-for="t in noticeTypes" :key="t.itemValue" :label="t.itemLabel" :value="Number(t.itemValue)" />
          </el-select>
          <div class="form-tip">选项来自数据字典 sys_notice_type —— 改字典即改这里，不用发版</div>
        </el-form-item>
        <el-form-item label="内容" prop="noticeContent">
          <el-input v-model="form.noticeContent" type="textarea" :rows="7" placeholder="公告正文" />
        </el-form-item>
        <el-form-item label="置顶">
          <el-switch v-model="form.isTop" :active-value="1" :inactive-value="0" />
          <span class="form-tip inline">置顶公告会排在前面，且优先显示在前台横幅</span>
        </el-form-item>
        <el-form-item label="生效时间">
          <el-date-picker v-model="form.startTime" type="datetime" placeholder="留空 = 立即生效"
                          value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%" />
        </el-form-item>
        <el-form-item label="失效时间">
          <el-date-picker v-model="form.endTime" type="datetime" placeholder="留空 = 永久有效"
                          value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" show-word-limit />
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
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'
import { getDictItems } from '../../api/dict'
import {
  changeNoticeStatus, createNotice, deleteNotice, getNoticePage, updateNotice
} from '../../api/notice'

const userStore = useUserStore()

const loading = ref(false)
const saving = ref(false)
const rows = ref([])
const total = ref(0)
const query = reactive({ pageNum: 1, pageSize: 10, keyword: '', publishStatus: null, noticeType: null })

/** 公告类型来自字典，不在前端写死 */
const noticeTypes = ref([])

/* ---------------- 字典驱动渲染 ---------------- */
async function loadNoticeTypes() {
  try {
    const res = await getDictItems('sys_notice_type')
    noticeTypes.value = res.data || []
  } catch {
    // 字典取不到时给一个兜底，页面仍然可用（教学项目里宁可降级也不白屏）
    noticeTypes.value = [
      { itemValue: '1', itemLabel: '通知', tagType: 'info' },
      { itemValue: '2', itemLabel: '公告', tagType: 'warning' }
    ]
  }
}

const typeLabel = (v) => noticeTypes.value.find((t) => Number(t.itemValue) === v)?.itemLabel || v
const typeTag = (v) => noticeTypes.value.find((t) => Number(t.itemValue) === v)?.tagType || undefined

const statusMap = {
  0: { label: '草稿', tag: 'info' },
  1: { label: '已发布', tag: 'success' },
  2: { label: '已下线', tag: 'warning' }
}
const statusLabel = (v) => statusMap[v]?.label || v
const statusTag = (v) => statusMap[v]?.tag

/* ---------------- 列表 ---------------- */
async function load() {
  loading.value = true
  try {
    // 空字符串别传给后端：MySQL 里 publishStatus='' 会隐式转成 0，把草稿当成条件
    const params = { ...query }
    if (params.publishStatus === null || params.publishStatus === '') delete params.publishStatus
    if (params.noticeType === null || params.noticeType === '') delete params.noticeType
    const res = await getNoticePage(params)
    rows.value = res.data.records
    total.value = res.data.total
  } catch {
    // 拦截器已提示
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  query.pageNum = 1
  load()
}

function handleReset() {
  query.keyword = ''
  query.publishStatus = null
  query.noticeType = null
  query.pageNum = 1
  load()
}

/* ---------------- 弹窗 ---------------- */
const dialogVisible = ref(false)
const editingId = ref(null)
const editingPublished = ref(false)
const formRef = ref()
const form = reactive({
  noticeTitle: '', noticeType: 1, noticeContent: '', isTop: 0,
  startTime: null, endTime: null, remark: ''
})
const rules = {
  noticeTitle: [{ required: true, message: '请输入公告标题', trigger: 'blur' }],
  noticeType: [{ required: true, message: '请选择公告类型', trigger: 'change' }],
  noticeContent: [{ required: true, message: '请输入公告内容', trigger: 'blur' }]
}

function openDialog(row) {
  editingId.value = row ? row.id : null
  editingPublished.value = row ? row.publishStatus === 1 : false
  form.noticeTitle = row ? row.noticeTitle : ''
  form.noticeType = row ? row.noticeType : (noticeTypes.value[0] ? Number(noticeTypes.value[0].itemValue) : 1)
  form.noticeContent = row ? (row.noticeContent || '') : ''
  form.isTop = row ? row.isTop : 0
  form.startTime = row ? row.startTime : null
  form.endTime = row ? row.endTime : null
  form.remark = row ? row.remark : ''
  dialogVisible.value = true
}

async function handleSave() {
  try {
    await formRef.value.validate()
  } catch {
    return
  }
  saving.value = true
  try {
    if (editingId.value) {
      await updateNotice(editingId.value, { ...form })
    } else {
      await createNotice({ ...form })
    }
    ElMessage.success(editingId.value ? '保存成功' : '新增成功，当前为草稿状态')
    dialogVisible.value = false
    load()
  } catch {
    // 拦截器已提示（如"失效时间必须晚于生效时间"）
  } finally {
    saving.value = false
  }
}

/* ---------------- 状态流转 ---------------- */
async function handleStatus(row, value) {
  const action = value === 1 ? '发布' : '下线'
  try {
    await ElMessageBox.confirm(
      value === 1
        ? `发布后「${row.noticeTitle}」将立即对前台可见，确定发布吗？`
        : `下线后「${row.noticeTitle}」将从前台撤下，确定下线吗？`,
      `${action}确认`, { type: 'warning' })
  } catch {
    return
  }
  try {
    await changeNoticeStatus(row.id, value)
    ElMessage.success(action + '成功')
    load()
  } catch {
    // 拦截器已提示
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(`确定删除公告「${row.noticeTitle}」吗？`, '删除确认', { type: 'warning' })
  } catch {
    return
  }
  try {
    await deleteNotice(row.id)
    ElMessage.success('删除成功')
    load()
  } catch {
    // 拦截器已提示
  }
}

onMounted(() => {
  loadNoticeTypes()
  load()
})
</script>

<style scoped>
.page {
  height: 100%;
}

.toolbar {
  margin-bottom: 12px;
}

.toolbar-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.filters {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.pager {
  margin-top: 12px;
  display: flex;
  justify-content: flex-end;
}

.mr6 {
  margin-right: 6px;
}

.muted {
  color: #909399;
}

.small {
  font-size: 12px;
  color: #606266;
}

.form-tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.5;
  margin-top: 2px;
}

.form-tip.inline {
  margin-top: 0;
  margin-left: 10px;
}

.mb12 {
  margin-bottom: 12px;
}
</style>
