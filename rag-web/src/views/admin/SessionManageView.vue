<template>
  <div class="page">
    <!--
      管理端跨用户会话列表：只读 + 筛选 + 翻页。
      与用户侧侧栏的区别是带 userId、能看到已删会话——
      排查"用户说删了但数据还在不在"就看 deleted 筛选。
    -->
    <el-card shadow="never" class="toolbar">
      <div class="toolbar-row">
        <div class="filters">
          <el-input v-model="query.keyword" placeholder="标题 / 会话 ID" clearable style="width: 240px"
                    @keyup.enter="fetchList" @clear="fetchList" />
          <el-input v-model="query.userId" placeholder="用户 ID" clearable style="width: 130px"
                    @keyup.enter="fetchList" @clear="fetchList" />
          <el-select v-model="query.deleted" placeholder="状态" clearable style="width: 120px"
                     @change="fetchList">
            <el-option label="正常" :value="0" />
            <el-option label="已删除" :value="1" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="fetchList">查询</el-button>
        </div>
      </div>
    </el-card>

    <el-card shadow="never" class="table-card">
      <el-table v-loading="loading" :data="rows" stripe border>
        <el-table-column prop="sessionId" label="会话 ID" width="290" show-overflow-tooltip />
        <el-table-column prop="userId" label="用户 ID" width="90" align="center" />
        <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">{{ row.title || '(空会话)' }}</template>
        </el-table-column>
        <el-table-column prop="messageCount" label="消息数" width="90" align="center" />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.deleted === 0 ? 'success' : 'info'" size="small">
              {{ row.deleted === 0 ? '正常' : '已删除' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="lastMessageTime" label="最后消息时间" width="170">
          <template #default="{ row }">{{ row.lastMessageTime || '-' }}</template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="170" />
        <el-table-column label="操作" width="110" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="goMessages(row)">看消息</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-model:current-page="query.pageNum" v-model:page-size="query.pageSize"
                     :total="total" layout="total, prev, pager, next, sizes" :page-sizes="[10, 20, 50]"
                     class="pager" @current-change="fetchList" @size-change="fetchList" />
    </el-card>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Search } from '@element-plus/icons-vue'
import { pageAdminSessions } from '../../api/chatAdmin'

const router = useRouter()

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = reactive({ pageNum: 1, pageSize: 10, keyword: '', userId: '', deleted: null })

async function fetchList() {
  loading.value = true
  try {
    const res = await pageAdminSessions({
      ...query,
      userId: query.userId || undefined,
      deleted: query.deleted ?? undefined
    })
    rows.value = res.data.records
    total.value = Number(res.data.total)
  } finally {
    loading.value = false
  }
}

/** 跳到消息管理页并带上会话 ID，那边直接按会话过滤出全部消息 */
function goMessages(row) {
  router.push({ path: '/admin/session/message', query: { sessionId: row.sessionId } })
}

onMounted(fetchList)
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
</style>
