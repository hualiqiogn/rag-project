<template>
  <div class="page">
    <el-row :gutter="12">
      <!-- ==================== 左：字典类型 ==================== -->
      <el-col :span="8">
        <el-card shadow="never" class="panel">
          <template #header>
            <div class="panel-head">
              <span class="panel-title">字典类型</span>
              <el-button v-if="userStore.hasPerm('sys:dict:add')" type="primary" size="small" :icon="Plus"
                         @click="openTypeDialog()">新增</el-button>
            </div>
          </template>

          <el-input v-model="typeQuery.keyword" placeholder="搜索字典名称 / 编码" clearable size="small"
                    :prefix-icon="Search" @keyup.enter="loadTypes(1)" @clear="loadTypes(1)" />

          <el-scrollbar height="calc(100vh - 290px)" class="type-list">
            <el-empty v-if="!types.length" description="暂无字典" :image-size="60" />
            <div v-for="t in types" :key="t.id" class="type-item"
                 :class="{ active: currentType && currentType.id === t.id }" @click="selectType(t)">
              <div class="type-main">
                <div class="type-line">
                  <span class="type-name">{{ t.dictName }}</span>
                  <el-tag size="small" :type="t.status === 0 ? 'info' : 'danger'" effect="plain">
                    {{ t.itemCount }} 项
                  </el-tag>
                </div>
                <div class="type-code">{{ t.dictType }}</div>
              </div>
              <div class="type-ops" @click.stop>
                <el-button v-if="userStore.hasPerm('sys:dict:edit')" link type="primary" size="small"
                           @click="openTypeDialog(t)">编辑</el-button>
                <el-button v-if="userStore.hasPerm('sys:dict:remove')" link type="danger" size="small"
                           @click="handleDeleteType(t)">删除</el-button>
              </div>
            </div>
          </el-scrollbar>

          <el-pagination v-model:current-page="typeQuery.pageNum" :page-size="typeQuery.pageSize"
                         :total="typeTotal" layout="total, prev, pager, next" small
                         @current-change="loadTypes()" />
        </el-card>
      </el-col>

      <!-- ==================== 右：字典项 ==================== -->
      <el-col :span="16">
        <el-card shadow="never" class="panel">
          <template #header>
            <div class="panel-head">
              <span class="panel-title">
                字典项
                <template v-if="currentType">
                  <el-tag size="small" effect="plain" class="ml8">{{ currentType.dictType }}</el-tag>
                </template>
              </span>
              <div class="head-actions">
                <el-input v-model="itemQuery.keyword" placeholder="搜索标签 / 键值" clearable size="small"
                          style="width: 180px" :prefix-icon="Search"
                          @keyup.enter="loadItems(1)" @clear="loadItems(1)" />
                <el-button v-if="userStore.hasPerm('sys:dict:add')" type="primary" size="small" :icon="Plus"
                           :disabled="!currentType" @click="openItemDialog()">新增项</el-button>
              </div>
            </div>
          </template>

          <el-empty v-if="!currentType" description="请先在左侧选择一个字典类型" :image-size="80" />

          <template v-else>
            <el-table v-loading="itemLoading" :data="items" stripe border style="width: 100%">
              <el-table-column label="标签" min-width="120">
                <template #default="{ row }">
                  <el-tag :type="row.tagType || undefined" size="small">{{ row.itemLabel }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="itemValue" label="键值" width="120" />
              <el-table-column prop="sort" label="排序" width="70" align="center" />
              <el-table-column label="默认" width="70" align="center">
                <template #default="{ row }">
                  <el-icon v-if="row.isDefault === 1" color="#67c23a"><Select /></el-icon>
                  <span v-else class="muted">—</span>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="80" align="center">
                <template #default="{ row }">
                  <el-tag :type="row.status === 0 ? 'success' : 'info'" size="small">
                    {{ row.status === 0 ? '正常' : '停用' }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip />
              <el-table-column label="操作" width="120" fixed="right">
                <template #default="{ row }">
                  <el-button v-if="userStore.hasPerm('sys:dict:edit')" link type="primary"
                             @click="openItemDialog(row)">编辑</el-button>
                  <el-button v-if="userStore.hasPerm('sys:dict:remove')" link type="danger"
                             @click="handleDeleteItem(row)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>

            <div class="pager">
              <el-pagination v-model:current-page="itemQuery.pageNum" v-model:page-size="itemQuery.pageSize"
                             :total="itemTotal" :page-sizes="[10, 20, 50]"
                             layout="total, sizes, prev, pager, next" @size-change="loadItems()"
                             @current-change="loadItems()" />
            </div>
          </template>
        </el-card>
      </el-col>
    </el-row>

    <!-- ==================== 字典类型弹窗 ==================== -->
    <el-dialog v-model="typeDialogVisible" :title="editingTypeId ? '编辑字典类型' : '新增字典类型'"
               width="480px" destroy-on-close>
      <el-form ref="typeFormRef" :model="typeForm" :rules="typeRules" label-width="90px">
        <el-form-item label="字典名称" prop="dictName">
          <el-input v-model="typeForm.dictName" maxlength="100" placeholder="如：用户性别" />
        </el-form-item>
        <el-form-item label="字典编码" prop="dictType">
          <el-input v-model="typeForm.dictType" :disabled="editingTypeId != null"
                    placeholder="如：sys_user_gender" />
          <div class="form-tip">代码里按这个编码取字典，创建后不可修改</div>
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="typeForm.status">
            <el-radio :value="0">正常</el-radio>
            <el-radio :value="1">停用</el-radio>
          </el-radio-group>
          <div class="form-tip">停用后，业务页面的下拉不再返回该字典的任何选项</div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="typeForm.remark" type="textarea" :rows="2" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="typeDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitType">保存</el-button>
      </template>
    </el-dialog>

    <!-- ==================== 字典项弹窗 ==================== -->
    <el-dialog v-model="itemDialogVisible" :title="editingItemId ? '编辑字典项' : '新增字典项'"
               width="520px" destroy-on-close>
      <el-form ref="itemFormRef" :model="itemForm" :rules="itemRules" label-width="90px">
        <el-form-item label="所属字典">
          <el-input :model-value="itemForm.dictType" disabled />
        </el-form-item>
        <el-form-item label="标签" prop="itemLabel">
          <el-input v-model="itemForm.itemLabel" maxlength="100" placeholder="显示给用户看的名称，如：男" />
        </el-form-item>
        <el-form-item label="键值" prop="itemValue">
          <el-input v-model="itemForm.itemValue" maxlength="100" placeholder="实际存库的值，如：1" />
          <div class="form-tip">同一字典下键值唯一；有业务数据引用后不要再改</div>
        </el-form-item>
        <el-form-item label="标签配色">
          <el-select v-model="itemForm.tagType" clearable placeholder="默认" style="width: 100%">
            <el-option v-for="c in tagOptions" :key="c.value" :label="c.label" :value="c.value">
              <el-tag :type="c.value || undefined" size="small">{{ c.label }}</el-tag>
            </el-option>
          </el-select>
          <div class="form-tip">预览：<el-tag :type="itemForm.tagType || undefined" size="small">
            {{ itemForm.itemLabel || '标签' }}</el-tag></div>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="itemForm.sort" :min="0" :max="999" />
        </el-form-item>
        <el-form-item label="设为默认">
          <el-switch v-model="itemForm.isDefault" :active-value="1" :inactive-value="0" />
          <div class="form-tip">同一字典下只能有一个默认项，设置后其它项会自动取消</div>
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="itemForm.status">
            <el-radio :value="0">正常</el-radio>
            <el-radio :value="1">停用</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="itemForm.remark" type="textarea" :rows="2" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="itemDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitItem">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search, Select } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'
import {
  createDictItem, createDictType, deleteDictItem, deleteDictType,
  getDictItemPage, getDictTypePage, updateDictItem, updateDictType
} from '../../api/dict'

const userStore = useUserStore()

/* ---------------- 左侧：字典类型 ---------------- */
const types = ref([])
const typeTotal = ref(0)
const typeQuery = reactive({ pageNum: 1, pageSize: 50, keyword: '' })
const currentType = ref(null)

/* ---------------- 右侧：字典项 ---------------- */
const items = ref([])
const itemTotal = ref(0)
const itemLoading = ref(false)
const itemQuery = reactive({ pageNum: 1, pageSize: 10, dictType: '', keyword: '' })

const tagOptions = [
  { label: '默认（蓝色）', value: 'primary' },
  { label: '成功（绿）', value: 'success' },
  { label: '信息（灰）', value: 'info' },
  { label: '警告（橙）', value: 'warning' },
  { label: '危险（红）', value: 'danger' }
]

/* ---------------- 弹窗 ---------------- */
const saving = ref(false)
const typeDialogVisible = ref(false)
const editingTypeId = ref(null)
const typeFormRef = ref()
const typeForm = reactive({ dictName: '', dictType: '', status: 0, remark: '' })
const typeRules = {
  dictName: [{ required: true, message: '请输入字典名称', trigger: 'blur' }],
  dictType: [
    { required: true, message: '请输入字典编码', trigger: 'blur' },
    { pattern: /^[a-z][a-z0-9_]{1,99}$/, message: '小写字母开头，只含小写字母/数字/下划线', trigger: 'blur' }
  ]
}

const itemDialogVisible = ref(false)
const editingItemId = ref(null)
const itemFormRef = ref()
const itemForm = reactive({
  dictType: '', itemLabel: '', itemValue: '', tagType: '', sort: 0, isDefault: 0, status: 0, remark: ''
})
const itemRules = {
  itemLabel: [{ required: true, message: '请输入标签', trigger: 'blur' }],
  itemValue: [{ required: true, message: '请输入键值', trigger: 'blur' }]
}

/* ---------------- 数据加载 ---------------- */
async function loadTypes(page) {
  if (page) typeQuery.pageNum = page
  try {
    const res = await getDictTypePage(typeQuery)
    types.value = res.data.records
    typeTotal.value = res.data.total
    // 首次进入或当前选中项不在列表里时，默认选第一个，避免右半边空着
    if (!currentType.value && types.value.length) {
      selectType(types.value[0])
    }
  } catch {
    // 拦截器已提示
  }
}

function selectType(t) {
  currentType.value = t
  itemQuery.dictType = t.dictType
  itemQuery.keyword = ''
  loadItems(1)
}

async function loadItems(page) {
  if (!currentType.value) return
  if (page) itemQuery.pageNum = page
  itemLoading.value = true
  try {
    const res = await getDictItemPage(itemQuery)
    items.value = res.data.records
    itemTotal.value = res.data.total
  } catch {
    // 拦截器已提示
  } finally {
    itemLoading.value = false
  }
}

/* ---------------- 字典类型操作 ---------------- */
function openTypeDialog(row) {
  editingTypeId.value = row ? row.id : null
  typeForm.dictName = row ? row.dictName : ''
  typeForm.dictType = row ? row.dictType : ''
  typeForm.status = row ? row.status : 0
  typeForm.remark = row ? row.remark : ''
  typeDialogVisible.value = true
}

async function submitType() {
  try {
    await typeFormRef.value.validate()
  } catch {
    return
  }
  saving.value = true
  try {
    const res = editingTypeId.value
      ? await updateDictType(editingTypeId.value, { ...typeForm })
      : await createDictType({ ...typeForm })
    ElMessage.success(editingTypeId.value ? '修改成功' : '新增成功')
    typeDialogVisible.value = false
    // 编辑的是当前选中项时，同步刷新右侧标题
    if (currentType.value && currentType.value.id === res.data.id) {
      currentType.value = res.data
      itemQuery.dictType = res.data.dictType
    }
    await loadTypes()
  } catch {
    // 拦截器已提示
  } finally {
    saving.value = false
  }
}

async function handleDeleteType(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除字典「${row.dictName}」吗？该操作不可恢复。`, '删除确认', { type: 'warning' })
  } catch {
    return
  }
  try {
    await deleteDictType(row.id)
    ElMessage.success('删除成功')
    if (currentType.value && currentType.value.id === row.id) {
      currentType.value = null
      items.value = []
      itemTotal.value = 0
    }
    await loadTypes(1)
  } catch {
    // 有字典项 / 内置字典时后端会拒绝，拦截器已提示原因
  }
}

/* ---------------- 字典项操作 ---------------- */
function openItemDialog(row) {
  editingItemId.value = row ? row.id : null
  itemForm.dictType = currentType.value.dictType
  itemForm.itemLabel = row ? row.itemLabel : ''
  itemForm.itemValue = row ? row.itemValue : ''
  itemForm.tagType = row ? row.tagType : ''
  itemForm.sort = row ? row.sort : 0
  itemForm.isDefault = row ? row.isDefault : 0
  itemForm.status = row ? row.status : 0
  itemForm.remark = row ? row.remark : ''
  itemDialogVisible.value = true
}

async function submitItem() {
  try {
    await itemFormRef.value.validate()
  } catch {
    return
  }
  saving.value = true
  try {
    const body = { ...itemForm, tagType: itemForm.tagType || null }
    if (editingItemId.value) {
      await updateDictItem(editingItemId.value, body)
    } else {
      await createDictItem(body)
    }
    ElMessage.success(editingItemId.value ? '修改成功' : '新增成功')
    itemDialogVisible.value = false
    await Promise.all([loadItems(), loadTypes(typeQuery.pageNum)])
  } catch {
    // 拦截器已提示
  } finally {
    saving.value = false
  }
}

async function handleDeleteItem(row) {
  try {
    await ElMessageBox.confirm(`确定删除字典项「${row.itemLabel}」吗？`, '删除确认', { type: 'warning' })
  } catch {
    return
  }
  try {
    await deleteDictItem(row.id)
    ElMessage.success('删除成功')
    await Promise.all([loadItems(), loadTypes(typeQuery.pageNum)])
  } catch {
    // 拦截器已提示
  }
}

onMounted(() => loadTypes())
</script>

<style scoped>
.page {
  height: 100%;
}

.panel {
  height: 100%;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.panel-title {
  font-weight: 600;
  font-size: 14px;
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.type-list {
  margin-top: 10px;
}

.type-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 10px;
  border-radius: 6px;
  cursor: pointer;
  border: 1px solid transparent;
  transition: background-color 0.15s;
}

.type-item:hover {
  background-color: #f5f7fa;
}

.type-item.active {
  background-color: #ecf5ff;
  border-color: #b3d8ff;
}

.type-main {
  min-width: 0;
}

.type-line {
  display: flex;
  align-items: center;
  gap: 6px;
}

.type-name {
  font-size: 14px;
  color: #303133;
  font-weight: 500;
}

.type-code {
  font-size: 12px;
  color: #909399;
  margin-top: 2px;
}

.type-ops {
  display: flex;
  gap: 2px;
  flex-shrink: 0;
}

.pager {
  margin-top: 12px;
  display: flex;
  justify-content: flex-end;
}

.ml8 {
  margin-left: 8px;
}

.muted {
  color: #c0c4cc;
}

.form-tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.5;
  margin-top: 2px;
}
</style>
