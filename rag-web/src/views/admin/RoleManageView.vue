<template>
  <div class="page">
    <!-- 工具条 -->
    <el-card shadow="never" class="toolbar">
      <div class="toolbar-row">
        <div class="filters">
          <el-input v-model="query.keyword" placeholder="搜索角色名 / 标识" clearable style="width: 240px"
                    :prefix-icon="Search" @keyup.enter="handleSearch" @clear="handleSearch" />
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
        <div class="actions">
          <!-- 按钮级权限： perms 来自登录返回的 sys_menu F 节点 -->
          <el-button v-if="userStore.hasPerm('sys:role:add')" type="primary" :icon="Plus" @click="openCreate">
            新增角色
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 角色表 -->
    <el-card shadow="never" class="table-card">
      <el-table v-loading="loading" :data="rows" stripe border style="width: 100%">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="roleName" label="角色名称" width="150" />
        <el-table-column label="角色标识" width="130">
          <template #default="{ row }">
            <el-tag size="small">{{ row.roleKey }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="数据范围" width="100">
          <template #default="{ row }">{{ dataScopeText(row.dataScope) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <el-tag :type="row.status === 0 ? 'success' : 'info'" size="small">
              {{ row.status === 0 ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="用户数" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.userCount > 0 ? 'primary' : 'info'" size="small" effect="plain">
              {{ row.userCount }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="200" show-overflow-tooltip />
        <el-table-column prop="createTime" label="创建时间" width="170" />
        <el-table-column label="操作" width="230" fixed="right">
          <template #default="{ row }">
            <el-button v-if="userStore.hasPerm('sys:role:edit')" link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="userStore.hasPerm('sys:role:assignMenu')" link type="primary" @click="openMenus(row)">分配菜单</el-button>
            <!-- 超级管理员不可删，前端直接禁用；后端还有第二道校验 -->
            <el-button v-if="userStore.hasPerm('sys:role:remove')" link type="danger"
                       :disabled="row.id === 1" @click="handleDelete(row)">删除</el-button>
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
    <el-dialog v-model="editVisible" :title="editingId ? '编辑角色' : '新增角色'" width="480px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="角色名称" prop="roleName">
          <el-input v-model="form.roleName" maxlength="50" placeholder="如：内容审核员" />
        </el-form-item>
        <el-form-item label="角色标识" prop="roleKey">
          <el-input v-model="form.roleKey" :disabled="editingId != null" placeholder="如：AUDITOR" />
          <div class="form-tip">代码与 JWT 里用它判断权限，创建后不可修改</div>
        </el-form-item>
        <el-form-item label="数据范围">
          <el-select v-model="form.dataScope" style="width: 100%">
            <el-option label="全部数据" :value="1" />
            <el-option label="本部门数据" :value="2" />
            <el-option label="仅本人数据" :value="3" />
          </el-select>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" :max="999" />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="form.status" :disabled="editingId === 1">
            <el-radio :value="0">正常</el-radio>
            <el-radio :value="1">停用</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- 分配菜单弹窗 -->
    <el-dialog v-model="menuVisible" :title="`分配菜单 - ${menuRoleName}`" width="480px" destroy-on-close>
      <div class="menu-tip">
        勾选 = 授权。父节点会随子节点自动半选/全选；保存的是"全选 + 半选"的完整集合。
      </div>
      <el-tree ref="treeRef" :data="menuTree" show-checkbox node-key="id" default-expand-all
               :props="{ label: 'menuName', children: 'children' }" />
      <template #footer>
        <el-button @click="menuVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingMenus" @click="handleAssignMenus">保存授权</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'
import {
  assignRoleMenus, createRole, deleteRole, getMenuTree, getRoleMenuIds,
  getRolePage, updateRole
} from '../../api/role'

const userStore = useUserStore()

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = reactive({ pageNum: 1, pageSize: 10, keyword: '' })

const dataScopeMap = { 1: '全部数据', 2: '本部门', 3: '仅本人' }
const dataScopeText = (v) => dataScopeMap[v] ?? '仅本人'

async function load() {
  loading.value = true
  try {
    const res = await getRolePage(query)
    rows.value = res.data.records
    total.value = res.data.total
  } catch (e) {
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
  query.pageNum = 1
  load()
}

// ---------------- 新增 / 编辑 ----------------

const editVisible = ref(false)
const saving = ref(false)
const editingId = ref(null)
const formRef = ref(null)
const form = reactive({ roleName: '', roleKey: '', dataScope: 3, sort: 0, status: 0, remark: '' })

const rules = {
  roleName: [{ required: true, message: '请输入角色名称', trigger: 'blur' }],
  roleKey: [
    { required: true, message: '请输入角色标识', trigger: 'blur' },
    { pattern: /^[A-Z][A-Z0-9_]{1,49}$/, message: '大写字母开头，只含大写字母/数字/下划线', trigger: 'blur' }
  ]
}

function openCreate() {
  editingId.value = null
  Object.assign(form, { roleName: '', roleKey: '', dataScope: 3, sort: 0, status: 0, remark: '' })
  editVisible.value = true
}

function openEdit(row) {
  editingId.value = row.id
  Object.assign(form, {
    roleName: row.roleName, roleKey: row.roleKey, dataScope: row.dataScope,
    sort: row.sort, status: row.status, remark: row.remark
  })
  editVisible.value = true
}

async function handleSave() {
  await formRef.value.validate()
  saving.value = true
  try {
    if (editingId.value == null) {
      await createRole({ ...form })
      ElMessage.success('新增成功')
    } else {
      // roleKey 后端会忽略，这里不传，避免"看起来能改"的误会
      await updateRole(editingId.value, { ...form, roleKey: undefined })
      ElMessage.success('保存成功')
    }
    editVisible.value = false
    load()
  } catch (e) {
    // 拦截器已提示
  } finally {
    saving.value = false
  }
}

async function handleDelete(row) {
  await ElMessageBox.confirm(
    `确定删除角色「${row.roleName}」吗？删除后不可恢复。`,
    '删除确认', { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
  )
  await deleteRole(row.id)
  ElMessage.success('已删除')
  load()
}

// ---------------- 分配菜单 ----------------

const menuVisible = ref(false)
const savingMenus = ref(false)
const menuRoleName = ref('')
const menuRoleId = ref(null)
const menuTree = ref([])
const treeRef = ref(null)

/**
 * 回显只勾"真叶子"节点：
 * el-tree 父子联动模式下，勾选叶子会自动点亮祖先；
 * 如果把库里存的全量 ID（含父节点）直接 setCheckedKeys，
 * 父节点会被当成"手动全选"，把未授权的兄弟按钮也一起勾上——这是树回显最经典的坑。
 */
function collectLeafIds(nodes, checkedSet, acc) {
  for (const node of nodes) {
    if (node.children && node.children.length > 0) {
      collectLeafIds(node.children, checkedSet, acc)
    } else if (checkedSet.has(node.id)) {
      acc.push(node.id)
    }
  }
}

async function openMenus(row) {
  menuRoleId.value = row.id
  menuRoleName.value = row.roleName
  menuVisible.value = true

  // 树数据 + 已勾选 ID 并行拉取
  const [treeRes, idsRes] = await Promise.all([getMenuTree(), getRoleMenuIds(row.id)])
  menuTree.value = treeRes.data
  const checkedSet = new Set(idsRes.data)
  const leafIds = []
  collectLeafIds(menuTree.value, checkedSet, leafIds)

  // destroy-on-close 弹窗内组件要等渲染完成才能拿到 ref
  await nextTick()
  treeRef.value.setCheckedKeys(leafIds)
}

async function handleAssignMenus() {
  savingMenus.value = true
  try {
    // 全选 + 半选一起交上去：父节点没被勾选时，保存它才能保证"勾了子菜单，目录还在"
    const checked = treeRef.value.getCheckedKeys()
    const halfChecked = treeRef.value.getHalfCheckedKeys()
    await assignRoleMenus(menuRoleId.value, [...halfChecked, ...checked])
    ElMessage.success('授权已保存，相关用户重新登录后生效')
    menuVisible.value = false
  } catch (e) {
    // 拦截器已提示
  } finally {
    savingMenus.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.toolbar :deep(.el-card__body) {
  padding: 14px 16px;
}

.toolbar-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.filters {
  display: flex;
  gap: 8px;
  align-items: center;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}

.form-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.4;
  margin-top: 4px;
}

.menu-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-bottom: 10px;
}
</style>
