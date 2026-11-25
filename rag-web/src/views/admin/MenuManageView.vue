<template>
  <div class="page">
    <!-- 工具条 -->
    <el-card shadow="never" class="toolbar">
      <div class="toolbar-row">
        <div class="filters">
          <el-input v-model="keyword" placeholder="搜索菜单名 / 路由 / 权限标识" clearable
                    style="width: 260px" :prefix-icon="Search" />
          <el-button :icon="Sort" @click="toggleExpand">{{ expandAll ? '折叠全部' : '展开全部' }}</el-button>
          <el-button :icon="Refresh" @click="load">刷新</el-button>
        </div>
        <div class="actions">
          <el-button v-if="userStore.hasPerm('sys:menu:add')" type="primary" :icon="Plus"
                     @click="openCreate(null)">新增根菜单</el-button>
        </div>
      </div>
    </el-card>

    <!-- 菜单树形表格 -->
    <el-card shadow="never" class="table-card">
      <el-alert type="info" :closable="false" show-icon class="tip">
        <template #title>
          菜单表既是「界面结构」又是「权限字典」：M 目录 / C 菜单决定侧边栏，F 按钮只提供权限点。
          给角色授权在「角色管理 → 分配菜单」里做。
        </template>
      </el-alert>

      <el-table :key="tableKey" v-loading="loading" :data="displayRows" row-key="id"
                :tree-props="{ children: 'children' }" :default-expand-all="expandAll"
                stripe border style="width: 100%">
        <el-table-column label="菜单名称" min-width="230">
          <template #default="{ row }">
            <span class="menu-name">
              <el-icon class="menu-icon">
                <component :is="row.icon || (row.menuType === 'F' ? 'Pointer' : row.menuType === 'M' ? 'Folder' : 'Document')" />
              </el-icon>
              {{ row.menuName }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="类型" width="86" align="center">
          <template #default="{ row }">
            <el-tag :type="typeTag(row.menuType)" size="small" effect="plain">{{ typeText(row.menuType) }}</el-tag>
          </template>
        </el-table-column>

        <el-table-column label="路由地址" min-width="150">
          <template #default="{ row }">
            <span v-if="row.path" class="mono">{{ row.path }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>

        <el-table-column label="权限标识" min-width="160">
          <template #default="{ row }">
            <span v-if="row.perms" class="mono perms">{{ row.perms }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>

        <el-table-column prop="sort" label="排序" width="70" align="center" />

        <el-table-column label="可见" width="76" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.menuType !== 'F'" :type="row.visible === 0 ? 'success' : 'info'"
                    size="small" effect="plain">
              {{ row.visible === 0 ? '显示' : '隐藏' }}
            </el-tag>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>

        <el-table-column label="状态" width="80" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 0 ? 'success' : 'danger'" size="small">
              {{ row.status === 0 ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>

        <el-table-column label="角色引用" width="90" align="center">
          <template #default="{ row }">
            <el-tooltip :content="`已被 ${row.roleCount} 个角色授权`" placement="top">
              <el-tag :type="row.roleCount > 0 ? 'primary' : 'info'" size="small" effect="plain">
                {{ row.roleCount }}
              </el-tag>
            </el-tooltip>
          </template>
        </el-table-column>

        <el-table-column label="操作" width="200" align="center">
          <template #default="{ row }">
            <el-button v-if="row.menuType !== 'F' && userStore.hasPerm('sys:menu:add')"
                       link type="primary" @click="openCreate(row)">新增子项</el-button>
            <el-button v-if="userStore.hasPerm('sys:menu:edit')"
                       link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="userStore.hasPerm('sys:menu:remove')"
                       link type="danger" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 新增 / 编辑弹窗 -->
    <el-dialog v-model="editVisible" :title="editingId ? '编辑菜单' : '新增菜单'"
               width="580px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px">
        <el-form-item label="上级菜单" prop="parentId">
          <el-tree-select v-model="form.parentId" :data="parentOptions" node-key="id"
                          check-strictly default-expand-all :render-after-expand="false"
                          :props="{ label: 'menuName', children: 'children' }" style="width: 100%" />
        </el-form-item>

        <el-form-item label="菜单类型" prop="menuType">
          <el-radio-group v-model="form.menuType">
            <el-radio-button value="M">目录</el-radio-button>
            <el-radio-button value="C">菜单</el-radio-button>
            <el-radio-button value="F">按钮</el-radio-button>
          </el-radio-group>
        </el-form-item>

        <el-form-item label="菜单名称" prop="menuName">
          <el-input v-model="form.menuName" maxlength="50" placeholder="如：菜单管理" />
        </el-form-item>

        <!-- 目录 / 菜单才有路由地址；按钮在界面上没有位置 -->
        <el-form-item v-if="form.menuType !== 'F'" label="路由地址" prop="path">
          <el-input v-model="form.path" placeholder="如：/admin/menu，必须以 / 开头" />
        </el-form-item>

        <el-form-item v-if="form.menuType === 'C'" label="组件路径">
          <el-input v-model="form.component" placeholder="可选，动态路由扩展时用" />
        </el-form-item>

        <!-- 按钮的权限标识必填，菜单的选填（不填 = 登录且被授权即可访问） -->
        <el-form-item v-if="form.menuType === 'F'" label="权限标识" prop="perms"
                      :rules="[{ required: true, message: '按钮必须填写权限标识', trigger: 'blur' }]">
          <el-input v-model="form.perms" placeholder="如：sys:menu:add" />
          <div class="form-tip">按钮的唯一意义就是提供这个权限点，不填等于加了个没用的节点</div>
        </el-form-item>
        <el-form-item v-else-if="form.menuType === 'C'" label="权限标识">
          <el-input v-model="form.perms" placeholder="可选，如：sys:menu:list" />
          <div class="form-tip">页面级权限点，前端路由守卫按它拦截</div>
        </el-form-item>
        <el-form-item v-else label="权限标识">
          <el-input v-model="form.perms" placeholder="目录一般不需要权限标识" />
        </el-form-item>

        <el-form-item v-if="form.menuType !== 'F'" label="图标">
          <el-select v-model="form.icon" filterable clearable placeholder="选择 Element Plus 图标"
                     style="width: 100%">
            <template #prefix>
              <el-icon v-if="form.icon"><component :is="form.icon" /></el-icon>
            </template>
            <el-option v-for="ic in ICONS" :key="ic" :label="ic" :value="ic">
              <span class="icon-option">
                <el-icon><component :is="ic" /></el-icon>
                <span>{{ ic }}</span>
              </span>
            </el-option>
          </el-select>
        </el-form-item>

        <el-row :gutter="12">
          <el-col :span="8">
            <el-form-item label="排序">
              <el-input-number v-model="form.sort" :min="0" :max="9999" controls-position="right"
                               style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item v-if="form.menuType !== 'F'" label="可见" label-width="56px">
              <el-select v-model="form.visible" style="width: 100%">
                <el-option label="显示" :value="0" />
                <el-option label="隐藏" :value="1" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="状态" label-width="56px">
              <el-select v-model="form.status" style="width: 100%">
                <el-option label="正常" :value="0" />
                <el-option label="停用" :value="1" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search, Sort } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'
import { createMenu, deleteMenu, getMenuTree, updateMenu } from '../../api/menu'

const userStore = useUserStore()

/** 常用图标白名单：手输图标名太容易打错，给个可搜索的列表 */
const ICONS = [
  'Menu', 'Setting', 'Tools', 'User', 'UserFilled', 'Files', 'Folder', 'FolderOpened',
  'Document', 'DocumentCopy', 'Collection', 'Notebook', 'Reading', 'Memo', 'Tickets',
  'Bell', 'Cpu', 'DataLine', 'Histogram', 'PieChart', 'TrendCharts', 'Odometer', 'Grid',
  'List', 'Monitor', 'Download', 'Upload', 'Promotion', 'Connection', 'Link', 'Share',
  'Lock', 'Key', 'Star', 'Management', 'Operation', 'Platform', 'ChatDotRound', 'ChatLineRound'
]

const loading = ref(false)
const treeData = ref([])
const keyword = ref('')
const expandAll = ref(true)
const tableKey = ref(0)

const typeText = (t) => ({ M: '目录', C: '菜单', F: '按钮' }[t] || t)
const typeTag = (t) => ({ M: 'warning', C: 'primary', F: 'info' }[t] || 'info')

// ---------------- 数据加载 ----------------

async function load() {
  loading.value = true
  try {
    const res = await getMenuTree()
    treeData.value = res.data
  } catch (e) {
    // 拦截器已提示
  } finally {
    loading.value = false
  }
}

/**
 * 前端本地过滤：命中节点及其祖先链都要保留，否则搜出来的子节点挂不到树上就看不见
 */
function filterTree(nodes, kw) {
  const out = []
  for (const n of nodes) {
    const kids = filterTree(n.children || [], kw)
    const hit = (n.menuName || '').includes(kw)
      || (n.path || '').includes(kw)
      || (n.perms || '').includes(kw)
    if (hit || kids.length) {
      out.push({ ...n, children: kids })
    }
  }
  return out
}

const displayRows = computed(() => {
  const kw = keyword.value.trim()
  return kw ? filterTree(treeData.value, kw) : treeData.value
})

// 搜索时强制展开，否则命中的深节点还在折叠的父节点里，看起来像"没搜到"
watch(keyword, (v) => {
  if (v.trim()) {
    expandAll.value = true
    tableKey.value++
  }
})

/**
 * 展开 / 折叠全部
 *
 * el-table 的 default-expand-all 只在初始化时生效，运行期改它没反应，
 * 所以用「换 key 强制重建组件」这个笨办法——比逐个调 toggleRowExpansion 稳定。
 */
function toggleExpand() {
  expandAll.value = !expandAll.value
  tableKey.value++
}

// ---------------- 新增 / 编辑 ----------------

const editVisible = ref(false)
const saving = ref(false)
const editingId = ref(null)
const formRef = ref(null)

const form = reactive({
  parentId: 0,
  menuType: 'C',
  menuName: '',
  path: '',
  component: '',
  perms: '',
  icon: '',
  sort: 0,
  visible: 0,
  status: 0,
  remark: ''
})

const rules = {
  menuName: [{ required: true, message: '请输入菜单名称', trigger: 'blur' }],
  menuType: [{ required: true, message: '请选择菜单类型', trigger: 'change' }],
  path: [
    { required: true, message: '请输入路由地址', trigger: 'blur' },
    { pattern: /^\//, message: '必须以 / 开头，例如 /admin/menu', trigger: 'blur' }
  ]
}

/**
 * 上级菜单候选
 *
 * 一个 filter 同时解决两个问题：
 *   ① 按钮（F）不能当父节点 —— 过滤掉 menuType === 'F'
 *   ② 编辑时不能选自己或自己的子孙（否则成环）—— 过滤掉自己，
 *      由于是递归 map，自己的整棵子树会跟着一起消失
 * 后端还有第二道 checkNotSelfOrDescendant 兜底，前端这层只是让用户根本选不到。
 */
const parentOptions = computed(() => {
  const excludeId = editingId.value
  function prune(nodes) {
    return nodes
      .filter((n) => n.menuType !== 'F' && n.id !== excludeId)
      .map((n) => ({ ...n, children: prune(n.children || []) }))
  }
  return [{ id: 0, menuName: '顶级菜单', children: prune(treeData.value) }]
})

function resetForm() {
  Object.assign(form, {
    parentId: 0, menuType: 'C', menuName: '', path: '', component: '',
    perms: '', icon: '', sort: 0, visible: 0, status: 0, remark: ''
  })
}

function openCreate(parentRow) {
  editingId.value = null
  resetForm()
  if (parentRow) {
    form.parentId = parentRow.id
    // 在某个节点下新增，默认建"菜单"（C）；想要按钮，用户在类型里切换
    form.menuType = 'C'
    form.sort = (parentRow.children?.length || 0) + 1
  } else {
    // 根级新增默认建"目录"（M），这是最常建的场景
    form.menuType = 'M'
  }
  editVisible.value = true
}

function openEdit(row) {
  editingId.value = row.id
  Object.assign(form, {
    parentId: row.parentId,
    menuType: row.menuType,
    menuName: row.menuName,
    path: row.path || '',
    component: row.component || '',
    perms: row.perms || '',
    icon: row.icon || '',
    sort: row.sort ?? 0,
    visible: row.visible ?? 0,
    status: row.status ?? 0,
    remark: row.remark || ''
  })
  editVisible.value = true
}

async function handleSave() {
  await formRef.value.validate()
  saving.value = true
  try {
    // 按钮节点不传 path / component / icon：后端也会强制清空，
    // 前端先清一遍是为了"提交了什么就是什么"，看请求体能对得上
    const payload = { ...form }
    if (payload.menuType === 'F') {
      payload.path = null
      payload.component = null
      payload.icon = null
      payload.visible = 1
    }
    if (editingId.value == null) {
      await createMenu(payload)
      ElMessage.success('新增成功')
    } else {
      await updateMenu(editingId.value, payload)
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

// ---------------- 删除 ----------------

async function handleDelete(row) {
  const warns = []
  if (row.children && row.children.length) {
    warns.push(`该节点下还有 ${row.children.length} 个子菜单，需先删除子菜单`)
  } else if (row.roleCount > 0) {
    warns.push(`该菜单已被 ${row.roleCount} 个角色授权，删除后这些角色会同时失去该权限`)
  }
  const message = `确定删除「${row.menuName}」吗？`
    + (warns.length ? `\n\n注意：${warns.join('；')}` : '')

  try {
    await ElMessageBox.confirm(message, '删除确认', {
      type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消'
    })
  } catch {
    return
  }
  try {
    await deleteMenu(row.id)
    ElMessage.success('已删除')
    load()
  } catch (e) {
    // 后端会拒绝"有子节点"/"菜单管理自身"，提示已由拦截器弹出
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

.tip {
  margin-bottom: 12px;
}

.menu-name {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.menu-icon {
  color: var(--el-text-color-secondary);
}

.mono {
  font-family: Consolas, Monaco, monospace;
  font-size: 12px;
}

.perms {
  color: var(--el-color-primary);
}

.muted {
  color: var(--el-text-color-placeholder);
}

.form-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.4;
  margin-top: 4px;
}

.icon-option {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}
</style>
