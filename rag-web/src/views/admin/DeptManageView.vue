<template>
  <div class="page">
    <!--
      部门用"树形表格"而不是两栏（左树右表）：
      本项目的部门字段少（负责人/电话/邮箱），一屏放得下，
      两栏布局是字段多的系统（如几百人的组织架构）才需要的复杂度。
    -->
    <el-card shadow="never" class="table-card">
      <div class="toolbar">
        <div class="hint">
          祖级路径由服务端按上级推导，移动部门时子孙路径自动重算；
          部门下还有在职用户时不允许删除。
        </div>
        <el-button v-if="userStore.hasPerm('sys:dept:list')" type="primary" :icon="Plus"
                   @click="openCreate(null)">新增根部门</el-button>
      </div>

      <el-table v-loading="loading" :data="tree" row-key="id" :tree-props="{ children: 'children' }"
                stripe border default-expand-all style="width: 100%">
        <el-table-column prop="deptName" label="部门名称" min-width="220" />
        <el-table-column prop="leader" label="负责人" width="110" />
        <el-table-column prop="phone" label="联系电话" width="140" />
        <el-table-column prop="email" label="邮箱" min-width="160" show-overflow-tooltip />
        <el-table-column prop="sort" label="排序" width="70" align="center" />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 0 ? 'success' : 'info'" size="small">
              {{ row.status === 0 ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="230" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" :icon="Plus" @click="openCreate(row.id)">子部门</el-button>
            <el-button link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" :icon="Delete" @click="handleRemove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 新增 / 编辑弹窗 -->
    <el-dialog v-model="dialog.visible" :title="dialog.title" width="520px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="上级部门">
          <el-tree-select v-model="form.parentId" :data="parentOptions" check-strictly
                          :render-after-expand="false" style="width: 100%"
                          placeholder="不选则为根部门" clearable />
        </el-form-item>
        <el-form-item label="部门名称" prop="deptName">
          <el-input v-model="form.deptName" maxlength="50" placeholder="如：研发部" />
        </el-form-item>
        <el-form-item label="负责人">
          <el-input v-model="form.leader" maxlength="50" />
        </el-form-item>
        <el-form-item label="联系电话">
          <el-input v-model="form.phone" maxlength="20" />
        </el-form-item>
        <el-form-item label="邮箱">
          <el-input v-model="form.email" maxlength="100" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="form.status">
            <el-radio :value="0">正常</el-radio>
            <el-radio :value="1">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="dialog.saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Edit, Delete } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'
import { createDept, getDeptTree, removeDept, updateDept } from '../../api/dept'

const userStore = useUserStore()
const loading = ref(false)
const tree = ref([])
const formRef = ref()

// 弹窗状态：editingId 有值 = 编辑模式
const dialog = reactive({ visible: false, title: '', saving: false, editingId: null })

const form = reactive({
  parentId: null,
  deptName: '',
  leader: '',
  phone: '',
  email: '',
  sort: 0,
  status: 0
})

const rules = {
  deptName: [{ required: true, message: '请输入部门名称', trigger: 'blur' }]
}

/**
 * 上级部门下拉树：根节点 + 现有部门树。
 * check-strictly 让父节点也能被选中（el-tree-select 默认只在叶子可选）。
 * 编辑时把自己的子树从选项里剔除，防止把部门挂到自己名下（后端也会拦）。
 */
const parentOptions = computed(() => {
  const root = { id: 0, deptName: '根部门（顶级）', children: tree.value }
  if (dialog.editingId == null) {
    return [root]
  }
  const strip = (nodes) => nodes
    .filter((n) => n.id !== dialog.editingId)
    .map((n) => ({ ...n, children: n.children ? strip(n.children) : [] }))
  return [{ ...root, children: strip(tree.value) }]
})

async function loadTree() {
  loading.value = true
  try {
    const res = await getDeptTree()
    tree.value = res.data ?? []
  } finally {
    loading.value = false
  }
}

function resetForm(parentId) {
  form.parentId = parentId
  form.deptName = ''
  form.leader = ''
  form.phone = ''
  form.email = ''
  form.sort = 0
  form.status = 0
}

function openCreate(parentId) {
  dialog.editingId = null
  dialog.title = parentId == null ? '新增根部门' : '新增子部门'
  resetForm(parentId == null ? null : parentId)
  dialog.visible = true
}

function openEdit(row) {
  dialog.editingId = row.id
  dialog.title = '编辑部门'
  form.parentId = row.parentId === 0 ? null : row.parentId
  form.deptName = row.deptName
  form.leader = row.leader || ''
  form.phone = row.phone || ''
  form.email = row.email || ''
  form.sort = row.sort ?? 0
  form.status = row.status ?? 0
  dialog.visible = true
}

async function handleSave() {
  try {
    await formRef.value.validate()
  } catch {
    return
  }
  dialog.saving = true
  try {
    const payload = { ...form, parentId: form.parentId ?? 0 }
    if (dialog.editingId == null) {
      await createDept(payload)
      ElMessage.success('新增成功')
    } else {
      await updateDept(dialog.editingId, payload)
      ElMessage.success('修改成功')
    }
    dialog.visible = false
    await loadTree()
  } finally {
    dialog.saving = false
  }
}

async function handleRemove(row) {
  try {
    await ElMessageBox.confirm(`确定删除部门「${row.deptName}」吗？`, '提示', { type: 'warning' })
  } catch {
    return
  }
  try {
    await removeDept(row.id)
    ElMessage.success('删除成功')
    await loadTree()
  } catch {
    // 失败提示由 request 拦截器统一弹出（如"还有 N 个用户"）
  }
}

onMounted(loadTree)
</script>

<style scoped>
.page {
  max-width: 1100px;
}

.table-card :deep(.el-card__body) {
  padding-top: 14px;
}

.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
}

.hint {
  color: #909399;
  font-size: 12px;
}
</style>
