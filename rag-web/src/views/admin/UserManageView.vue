<template>
  <div class="page">
    <!--
      两类用户共用一个页面，用 Tab 切换。
      为什么不拆成两个菜单：两者的操作（编辑、重置密码、启停、删除）几乎完全重合，
      差别只是"有没有部门/角色"和"能不能新增"。拆两页等于把同一套逻辑抄两遍。
    -->
    <el-tabs v-model="activeType" class="type-tabs" @tab-change="handleTabChange">
      <el-tab-pane :name="1">
        <template #label>
          <span class="tab-label">
            <el-icon><Avatar /></el-icon>
            后台管理用户
            <el-tag size="small" type="danger" effect="plain">能进后台</el-tag>
          </span>
        </template>
      </el-tab-pane>
      <el-tab-pane :name="2">
        <template #label>
          <span class="tab-label">
            <el-icon><UserFilled /></el-icon>
            前台注册用户
            <el-tag size="small" type="info" effect="plain">只能聊天</el-tag>
          </span>
        </template>
      </el-tab-pane>
    </el-tabs>

    <!-- 工具条 -->
    <el-card shadow="never" class="toolbar">
      <div class="toolbar-row">
        <div class="filters">
          <el-input v-model="query.keyword" placeholder="搜索账号 / 昵称" clearable style="width: 240px"
                    :prefix-icon="Search" @keyup.enter="handleSearch" @clear="handleSearch" />
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
        <div class="actions">
          <!--
            前台用户不提供"新增"：他们的唯一入口是登录页的注册按钮。
            后台能直接造前台账号的话，前台注册流程就形同虚设，
            而且会绕开注册时的校验（账号规则、密码强度）。
          -->
          <el-tooltip v-if="activeType === 2"
                      content="前台用户由用户自助注册产生，后台只做管理，不代建账号" placement="top">
            <span>
              <el-button :icon="Plus" disabled>新增用户</el-button>
            </span>
          </el-tooltip>
          <el-button v-else-if="userStore.hasPerm('sys:user:add')" type="primary" :icon="Plus"
                     @click="openCreate">新增用户</el-button>
        </div>
      </div>
    </el-card>

    <!-- 数据表 -->
    <el-card shadow="never" class="table-card">
      <el-table v-loading="loading" :data="rows" stripe border style="width: 100%">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="username" label="账号" width="130" />
        <el-table-column prop="nickname" label="昵称" width="120" show-overflow-tooltip />
        <el-table-column label="性别" width="70">
          <template #default="{ row }">{{ genderText(row.gender) }}</template>
        </el-table-column>

        <!-- 后台用户：部门 + 角色 -->
        <template v-if="activeType === 1">
          <el-table-column label="部门" width="120">
            <template #default="{ row }">{{ row.deptName || '-' }}</template>
          </el-table-column>
          <el-table-column label="角色" min-width="150">
            <template #default="{ row }">
              <el-tag v-for="rn in row.roleNames || []" :key="rn" size="small"
                      :type="rn === '超级管理员' ? 'danger' : 'info'" style="margin-right: 4px">
                {{ rn }}
              </el-tag>
              <span v-if="!row.roleNames || row.roleNames.length === 0" class="muted">未分配</span>
            </template>
          </el-table-column>
        </template>

        <!-- 前台用户：注册来源用注册时间表达 -->
        <template v-else>
          <el-table-column prop="createTime" label="注册时间" width="170" />
        </template>

        <el-table-column prop="phone" label="手机号" width="130">
          <template #default="{ row }">{{ row.phone || '-' }}</template>
        </el-table-column>
        <el-table-column prop="email" label="邮箱" min-width="170" show-overflow-tooltip>
          <template #default="{ row }">{{ row.email || '-' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 0 ? 'success' : 'danger'" size="small">
              {{ row.status === 0 ? '正常' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="lastLoginTime" label="最后登录" width="160">
          <template #default="{ row }">{{ row.lastLoginTime || '从未登录' }}</template>
        </el-table-column>

        <el-table-column label="操作" width="290" fixed="right">
          <template #default="{ row }">
            <el-button v-if="userStore.hasPerm('sys:user:edit')" link type="primary"
                       @click="openEdit(row)">编辑</el-button>
            <el-button v-if="userStore.hasPerm('sys:user:resetPwd')" link type="warning"
                       @click="openResetPwd(row)">重置密码</el-button>
            <el-button v-if="activeType === 1 && userStore.hasPerm('sys:user:assignRole')"
                       link type="primary" @click="openAssignRole(row)">分配角色</el-button>
            <el-button v-if="userStore.hasPerm('sys:user:edit')" link
                       :type="row.status === 0 ? 'info' : 'success'"
                       @click="handleToggleStatus(row)">
              {{ row.status === 0 ? '禁用' : '启用' }}
            </el-button>
            <el-button v-if="userStore.hasPerm('sys:user:remove')" link type="danger"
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
    <el-dialog v-model="formVisible" :title="formTitle" width="640px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="92px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="登录账号" prop="username">
              <!-- 账号创建后不可改：JWT 里冻结着 username，改了日志和审计会前后对不上 -->
              <el-input v-model="form.username" :disabled="isEdit" placeholder="字母开头，4~20 位" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item v-if="!isEdit" label="初始密码" prop="password">
              <el-input v-model="form.password" type="password" show-password placeholder="6~32 位" />
            </el-form-item>
          </el-col>
        </el-row>

        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="昵称" prop="nickname">
              <el-input v-model="form.nickname" placeholder="界面显示的名字" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="性别">
              <el-radio-group v-model="form.gender">
                <el-radio :value="0">未知</el-radio>
                <el-radio :value="1">男</el-radio>
                <el-radio :value="2">女</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
        </el-row>

        <!-- 部门 + 角色只对后台用户显示（前台用户没有组织归属，角色是系统绑定的） -->
        <el-row v-if="activeType === 1" :gutter="16">
          <el-col :span="12">
            <el-form-item label="所属部门" prop="deptId">
              <el-select v-model="form.deptId" placeholder="请选择部门" style="width: 100%">
                <el-option v-for="d in depts" :key="d.id" :label="d.deptName" :value="d.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="角色" prop="roleIds">
              <el-select v-model="form.roleIds" multiple placeholder="至少一个" style="width: 100%">
                <el-option v-for="r in roles" :key="r.id" :label="r.roleName" :value="r.id" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>

        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="手机号">
              <el-input v-model="form.phone" placeholder="11 位手机号" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="邮箱">
              <el-input v-model="form.email" placeholder="用于接收通知" />
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSubmit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码弹窗 -->
    <el-dialog v-model="pwdVisible" :title="`重置密码 - ${pwdUser?.nickname || ''}`" width="420px" destroy-on-close>
      <el-alert type="warning" :closable="false" show-icon style="margin-bottom: 14px"
                title="重置后原密码立即失效，同时会清零失败次数并解除锁定。" />
      <el-form ref="pwdFormRef" :model="pwdForm" :rules="pwdRules" label-width="80px">
        <el-form-item label="新密码" prop="newPassword">
          <el-input v-model="pwdForm.newPassword" type="password" show-password placeholder="6~32 位" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pwdVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleResetPwd">确定重置</el-button>
      </template>
    </el-dialog>

    <!-- 分配角色弹窗 -->
    <el-dialog v-model="roleVisible" :title="`分配角色 - ${roleUser?.nickname || ''}`" width="420px" destroy-on-close>
      <div class="role-tip">
        停用的角色也会显示（如实回显），但登录时不会生效；保存后用户需重新登录才拿到新角色。
      </div>
      <el-checkbox-group v-model="selectedRoleIds">
        <el-checkbox v-for="r in roles" :key="r.id" :value="r.id" class="role-item">
          {{ r.roleName }}
          <el-tag size="small" style="margin-left: 6px">{{ r.roleKey }}</el-tag>
        </el-checkbox>
      </el-checkbox-group>
      <template #footer>
        <el-button @click="roleVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleAssignRole">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Avatar, Plus, Refresh, Search, UserFilled } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'
import {
  changeUserStatus,
  createUser,
  deleteUser,
  getDepts,
  getUserDetail,
  getUserPage,
  resetUserPassword,
  updateUser
} from '../../api/user'
import { assignUserRoles, getEnabledRoles, getUserRoles } from '../../api/role'

const userStore = useUserStore()

const activeType = ref(1)
const loading = ref(false)
const saving = ref(false)
const rows = ref([])
const total = ref(0)
const depts = ref([])
const roles = ref([])

const query = reactive({
  pageNum: 1,
  pageSize: 10,
  keyword: ''
})

// ---------------- 列表 ----------------

async function load() {
  loading.value = true
  try {
    // userType 来自当前 Tab，后端会把它校验成 1 或 2 再写进 where，
    // 所以这里不存在"传错类型看到别人的数据"的可能
    const res = await getUserPage({ ...query, userType: activeType.value })
    rows.value = res.data.records
    total.value = res.data.total
  } catch (e) {
    // 拦截器已提示
  } finally {
    loading.value = false
  }
}

function handleTabChange() {
  query.pageNum = 1
  query.keyword = ''
  load()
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

const formVisible = ref(false)
const formRef = ref()
const isEdit = ref(false)
const editingId = ref(null)

const emptyForm = () => ({
  username: '',
  password: '',
  nickname: '',
  email: '',
  phone: '',
  gender: 0,
  deptId: null,
  roleIds: [],
  remark: ''
})
const form = reactive(emptyForm())

const formTitle = computed(() => (isEdit.value ? '编辑用户' : '新增后台用户'))

const formRules = computed(() => {
  const base = {
    nickname: [{ required: true, message: '请输入昵称', trigger: 'blur' }]
  }
  if (!isEdit.value) {
    base.username = [
      { required: true, message: '请输入登录账号', trigger: 'blur' },
      { pattern: /^[a-zA-Z][a-zA-Z0-9_]{3,19}$/, message: '字母开头，4~20 位字母/数字/下划线', trigger: 'blur' }
    ]
    base.password = [
      { required: true, message: '请输入初始密码', trigger: 'blur' },
      { min: 6, max: 32, message: '长度 6~32 位', trigger: 'blur' }
    ]
  }
  if (activeType.value === 1) {
    base.deptId = [{ required: true, message: '请选择所属部门', trigger: 'change' }]
    base.roleIds = [{ required: true, type: 'array', min: 1, message: '至少分配一个角色', trigger: 'change' }]
  }
  return base
})

function openCreate() {
  isEdit.value = false
  editingId.value = null
  Object.assign(form, emptyForm())
  formVisible.value = true
}

async function openEdit(row) {
  isEdit.value = true
  editingId.value = row.id
  Object.assign(form, emptyForm())
  formVisible.value = true
  try {
    // 用详情接口而不是列表行：列表里只有角色名、没有角色 ID，直接拿行数据会让
    // "编辑时角色选择框是空的"，一保存就把用户的角色清空了——很经典的坑
    const [detailRes, idsRes] = await Promise.all([getUserDetail(row.id), getUserRoles(row.id)])
    const d = detailRes.data
    Object.assign(form, {
      username: d.username,
      nickname: d.nickname,
      email: d.email || '',
      phone: d.phone || '',
      gender: d.gender ?? 0,
      deptId: d.deptId ?? null,
      remark: d.remark || '',
      roleIds: idsRes.data || []
    })
  } catch (e) {
    formVisible.value = false
  }
}

async function handleSubmit() {
  await formRef.value.validate()
  saving.value = true
  try {
    if (isEdit.value) {
      // 账号名、密码、类型都不提交——它们不属于"资料"
      await updateUser(editingId.value, {
        nickname: form.nickname,
        email: form.email,
        phone: form.phone,
        gender: form.gender,
        deptId: form.deptId,
        remark: form.remark,
        roleIds: activeType.value === 1 ? form.roleIds : undefined
      })
      ElMessage.success('保存成功')
    } else {
      await createUser({
        username: form.username,
        password: form.password,
        nickname: form.nickname,
        email: form.email,
        phone: form.phone,
        gender: form.gender,
        deptId: form.deptId,
        roleIds: form.roleIds,
        remark: form.remark
      })
      ElMessage.success('新增成功，请把初始密码告知使用者')
    }
    formVisible.value = false
    load()
  } catch (e) {
    // 拦截器已提示
  } finally {
    saving.value = false
  }
}

// ---------------- 重置密码 ----------------

const pwdVisible = ref(false)
const pwdFormRef = ref()
const pwdUser = ref(null)
const pwdForm = reactive({ newPassword: '' })
const pwdRules = {
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 32, message: '长度 6~32 位', trigger: 'blur' }
  ]
}

function openResetPwd(row) {
  pwdUser.value = row
  pwdForm.newPassword = ''
  pwdVisible.value = true
}

async function handleResetPwd() {
  await pwdFormRef.value.validate()
  saving.value = true
  try {
    await resetUserPassword(pwdUser.value.id, pwdForm.newPassword)
    ElMessage.success('密码已重置，原密码立即失效')
    pwdVisible.value = false
  } catch (e) {
    // 拦截器已提示
  } finally {
    saving.value = false
  }
}

// ---------------- 启用 / 禁用 / 删除 ----------------

async function handleToggleStatus(row) {
  const toDisable = row.status === 0
  try {
    await ElMessageBox.confirm(
      toDisable
        ? `禁用后「${row.nickname}」将无法登录，已登录的会话在刷新页面时会被踢出。确定禁用？`
        : `确定恢复「${row.nickname}」的登录权限？`,
      toDisable ? '禁用账号' : '启用账号',
      { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  try {
    await changeUserStatus(row.id, toDisable ? 1 : 0)
    ElMessage.success(toDisable ? '已禁用' : '已启用')
    load()
  } catch (e) {
    // 拦截器已提示（不能禁用自己 / 超管）
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(
      `删除「${row.nickname}（${row.username}）」？删除是逻辑删除，账号名仍然被占用，不能再用同样的名字注册。`,
      '删除用户',
      { type: 'warning', confirmButtonText: '确定删除', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  try {
    await deleteUser(row.id)
    ElMessage.success('已删除')
    load()
  } catch (e) {
    // 拦截器已提示（不能删自己 / 超管）
  }
}

// ---------------- 分配角色 ----------------

const roleVisible = ref(false)
const roleUser = ref(null)
const selectedRoleIds = ref([])

async function openAssignRole(row) {
  roleUser.value = row
  roleVisible.value = true
  const idsRes = await getUserRoles(row.id)
  selectedRoleIds.value = idsRes.data
}

async function handleAssignRole() {
  if (selectedRoleIds.value.length === 0) {
    ElMessage.warning('至少分配一个角色，否则用户将无法登录')
    return
  }
  saving.value = true
  try {
    await assignUserRoles(roleUser.value.id, selectedRoleIds.value)
    ElMessage.success('分配成功，用户重新登录后生效')
    roleVisible.value = false
    load()
  } catch (e) {
    // 拦截器已提示
  } finally {
    saving.value = false
  }
}

// ---------------- 其它 ----------------

const genderMap = { 0: '未知', 1: '男', 2: '女' }
const genderText = (g) => genderMap[g] ?? '未知'

async function loadOptions() {
  const [deptRes, roleRes] = await Promise.all([getDepts(), getEnabledRoles()])
  depts.value = deptRes.data
  roles.value = roleRes.data
}

onMounted(() => {
  loadOptions()
  load()
})
</script>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.type-tabs {
  margin-bottom: -8px;
}

.tab-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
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

.muted {
  color: var(--el-text-color-placeholder);
  font-size: 12px;
}

.role-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-bottom: 10px;
}

.role-item {
  display: flex;
  width: 100%;
  margin-right: 0;
}
</style>
