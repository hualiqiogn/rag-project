<template>
  <div class="page">
    <el-card shadow="never" class="tabs-card">
      <el-tabs v-model="activeTab">
        <!-- ==================== 大模型管理 ==================== -->
        <el-tab-pane label="大模型管理" name="model">
          <div class="toolbar-row">
            <div class="filters">
              <el-input v-model="query.keyword" placeholder="搜索名称 / 编码" clearable style="width: 220px"
                        :prefix-icon="Search" @keyup.enter="handleSearch" @clear="handleSearch" />
              <el-select v-model="query.modelType" placeholder="模型类型" clearable style="width: 140px"
                         @change="handleSearch">
                <el-option v-for="item in MODEL_TYPES" :key="item.value"
                           :label="item.label" :value="item.value" />
              </el-select>
              <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
              <el-button :icon="Refresh" @click="handleReset">重置</el-button>
            </div>
            <div class="actions">
              <el-button v-if="userStore.hasPerm('ai:model:add')" type="primary" :icon="Plus"
                         @click="openForm()">新增模型</el-button>
            </div>
          </div>

          <el-table v-loading="loading" :data="rows" stripe border style="width: 100%">
            <el-table-column label="模型名称" min-width="170" show-overflow-tooltip>
              <template #default="{ row }">
                <span>{{ row.modelName }}</span>
                <el-tag v-if="row.isDefault === 1" type="success" size="small" class="ml6">默认</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="模型编码" width="180" show-overflow-tooltip>
              <template #default="{ row }">
                <span class="mono">{{ row.modelCode }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="provider" label="厂商" width="110" />
            <el-table-column label="类型" width="90" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="typeTag(row.modelType)">{{ typeLabel(row.modelType) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="API Key" width="180" show-overflow-tooltip>
              <template #default="{ row }">
                <span v-if="row.hasKey" class="mono">{{ row.apiKeyMask }}</span>
                <el-tag v-else type="warning" size="small">未配置</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="参数" width="170">
              <template #default="{ row }">
                <span class="stat">T {{ numOrDash(row.temperature) }} · P {{ numOrDash(row.topP) }}</span>
                <br />
                <span class="stat">
                  {{ row.maxTokens || '—' }} tokens<template v-if="row.dimension"> · {{ row.dimension }} 维</template>
                </span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="90" align="center">
              <template #default="{ row }">
                <el-tag :type="row.status === 0 ? 'success' : 'info'" size="small">
                  {{ row.status === 0 ? '启用' : '停用' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="createTime" label="创建时间" width="170" />
            <el-table-column label="操作" width="210" align="center" fixed="right">
              <template #default="{ row }">
                <el-button v-if="userStore.hasPerm('ai:model:test')" link type="primary"
                           :loading="testingId === row.id" @click="handleTest(row)">测试</el-button>
                <el-button v-if="userStore.hasPerm('ai:model:edit')" link type="primary"
                           @click="openForm(row)">编辑</el-button>
                <el-button v-if="userStore.hasPerm('ai:model:remove')" link type="danger"
                           @click="handleDelete(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>

          <el-pagination class="pager" background layout="total, sizes, prev, pager, next"
                         :total="total" :current-page="query.pageNum" :page-size="query.pageSize"
                         :page-sizes="[10, 20, 50]"
                         @current-change="handlePageChange" @size-change="handleSizeChange" />
        </el-tab-pane>

        <!-- ==================== 场景配置 ==================== -->
        <el-tab-pane label="场景配置" name="scene">
          <div class="scene-tip">
            每个场景按顺序调用：排第 1 的是主模型，它调不通时自动切下一个。
            向量化场景不降级——换向量模型会让已入库的向量全部失真，所以只取第 1 个。
          </div>

          <el-empty v-if="!scenesLoading && scenes.length === 0" description="还没有场景数据，先执行 sql/77_ai_model_scene.sql" />

          <div v-loading="scenesLoading" class="scene-list">
            <el-card v-for="scene in scenes" :key="scene.scene" shadow="never" class="scene-card">
              <template #header>
                <div class="scene-head">
                  <div>
                    <span class="scene-name">{{ scene.label }}</span>
                    <el-tag size="small" class="ml6">{{ typeLabel(scene.modelType) }}</el-tag>
                    <span class="scene-code mono">{{ scene.scene }}</span>
                  </div>
                  <el-button v-if="canEditScene" size="small" :icon="Plus"
                             @click="openBind(scene)">绑定模型</el-button>
                </div>
                <div class="scene-desc">{{ scene.description }}</div>
              </template>

              <el-empty v-if="!scene.models || scene.models.length === 0"
                        description="该场景还没有可用模型，调用时会直接报错" :image-size="60" />
              <el-table v-else :data="scene.models" size="small" border>
                <el-table-column label="#" width="60" align="center">
                  <template #default="{ $index }">
                    <el-tag v-if="$index === 0" type="success" size="small">主</el-tag>
                    <span v-else class="muted">{{ $index + 1 }}</span>
                  </template>
                </el-table-column>
                <el-table-column prop="modelName" label="模型" min-width="150" show-overflow-tooltip />
                <el-table-column label="编码" min-width="160" show-overflow-tooltip>
                  <template #default="{ row }">
                    <span class="mono">{{ row.modelCode }}</span>
                  </template>
                </el-table-column>
                <el-table-column prop="provider" label="厂商" width="100" />
                <el-table-column label="Key" width="100" align="center">
                  <template #default="{ row }">
                    <el-tag v-if="row.hasKey" type="success" size="small">已配</el-tag>
                    <el-tag v-else type="warning" size="small">未配置</el-tag>
                  </template>
                </el-table-column>
                <el-table-column label="顺序" width="120" align="center">
                  <template #default="{ $index }">
                    <el-button link type="primary" :disabled="!canEditScene || $index === 0"
                               @click="moveSceneModel(scene, $index, -1)">上移</el-button>
                    <el-button link type="primary"
                               :disabled="!canEditScene || $index === scene.models.length - 1"
                               @click="moveSceneModel(scene, $index, 1)">下移</el-button>
                  </template>
                </el-table-column>
                <el-table-column label="操作" width="80" align="center">
                  <template #default="{ row }">
                    <el-button v-if="canEditScene" link type="danger"
                               @click="handleUnbind(scene, row)">解绑</el-button>
                  </template>
                </el-table-column>
              </el-table>
            </el-card>
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 新增 / 编辑模型 -->
    <el-dialog v-model="formVisible" :title="form.id ? '编辑模型' : '新增模型'" width="680px"
               @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item label="模型名称" prop="modelName">
          <el-input v-model="form.modelName" maxlength="100" placeholder="如：通义千问 Plus" />
        </el-form-item>

        <el-form-item label="模型编码" prop="modelCode">
          <el-input v-model="form.modelCode" maxlength="100" placeholder="如：qwen-plus / deepseek-chat" />
          <div class="tip">调用时真正传给厂商的名字，写错会直接 404。</div>
        </el-form-item>

        <el-form-item label="厂商" prop="provider">
          <el-select v-model="form.provider" filterable allow-create default-first-option
                     placeholder="选择或输入厂商" style="width: 240px">
            <el-option v-for="item in PROVIDERS" :key="item" :label="item" :value="item" />
          </el-select>
          <span class="hint">dashscope 走原生协议，其余走 OpenAI 兼容协议</span>
        </el-form-item>

        <el-form-item label="模型类型" prop="modelType">
          <el-radio-group v-model="form.modelType">
            <el-radio v-for="item in MODEL_TYPES" :key="item.value" :value="item.value">
              {{ item.label }}
            </el-radio>
          </el-radio-group>
        </el-form-item>

        <el-form-item label="接口地址">
          <el-input v-model="form.baseUrl" maxlength="255" placeholder="留空用厂商默认地址" />
        </el-form-item>

        <el-form-item label="API Key" :prop="form.id ? undefined : 'apiKey'">
          <el-input v-model="form.apiKey" type="password" show-password maxlength="255"
                    :placeholder="form.id ? '留空表示不修改' : '必填，明文提交，后端加密存储'" />
          <div class="tip">
            <template v-if="form.id">
              当前：{{ form.apiKeyMask || '未配置' }}。留空表示不修改原 Key；
              只有真填了新 Key 才会覆盖，改温度这类操作不会把 Key 清空。
            </template>
            <template v-else>
              提交后立即加密入库，列表里只显示打码值，任何接口都不会返回明文。
            </template>
          </div>
        </el-form-item>

        <el-form-item label="向量维度">
          <el-input-number v-model="form.dimension" :min="1" :max="8192" :step="128" />
          <span class="hint">仅向量/重排模型需要，须与知识库维度一致</span>
        </el-form-item>

        <el-form-item label="温度">
          <el-input-number v-model="form.temperature" :min="0" :max="2" :step="0.1" :precision="2" />
          <span class="hint">0 稳定，1 发散；问答建议 0.3~0.7</span>
        </el-form-item>

        <el-form-item label="Top P">
          <el-input-number v-model="form.topP" :min="0" :max="1" :step="0.05" :precision="2" />
        </el-form-item>

        <el-form-item label="最大输出">
          <el-input-number v-model="form.maxTokens" :min="1" :max="32768" :step="256" />
          <span class="hint">tokens</span>
        </el-form-item>

        <el-form-item label="设为默认">
          <el-switch v-model="form.isDefault" :active-value="1" :inactive-value="0" />
          <span class="hint">同类型只能有一个默认，设置后会自动取消其它模型的默认标记</span>
        </el-form-item>

        <el-form-item label="状态">
          <el-switch v-model="form.status" :active-value="0" :inactive-value="1" />
          <span class="hint">停用后不参与任何场景的调用</span>
        </el-form-item>

        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- 绑定模型到场景 -->
    <el-dialog v-model="bindVisible" :title="`绑定模型到「${bindScene.label || ''}」`" width="520px">
      <el-form label-width="90px">
        <el-form-item label="可选模型">
          <el-select v-model="bindModelId" filterable placeholder="选择要绑定的模型" style="width: 100%">
            <el-option v-for="item in bindCandidates" :key="item.id"
                       :label="`${item.modelName}（${item.modelCode}）`" :value="item.id">
              <span>{{ item.modelName }}</span>
              <span class="muted mono option-code">{{ item.modelCode }}</span>
            </el-option>
          </el-select>
          <div class="tip">
            只列出同类型、启用中、且还没绑定到该场景的模型。
            绑定时排到最后，需要提权就用列表里的「上移」。
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="bindVisible = false">取消</el-button>
        <el-button type="primary" :loading="binding" @click="handleBind">绑定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'
import {
  bindSceneModel,
  createModel,
  deleteModel,
  getModelPage,
  getSceneCandidates,
  getScenes,
  sortSceneModels,
  testModel,
  unbindSceneModel,
  updateModel
} from '../../api/model'

/** 与后端 ModelTypeEnum 对齐，避免两边各写一套数字 */
const MODEL_TYPES = [
  { value: 1, label: '对话' },
  { value: 2, label: '向量' },
  { value: 3, label: '重排' }
]

const PROVIDERS = ['dashscope', 'openai', 'deepseek', 'ollama']

const userStore = useUserStore()

/** 场景配置是一个独立写权限：能改模型不等于能改对话场景的降级顺序 */
const canEditScene = computed(() => userStore.hasPerm('ai:scene:edit'))

const activeTab = ref('model')

// ---------------------------- 列表
const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = reactive({ pageNum: 1, pageSize: 10, keyword: '', modelType: null })

// modelType 用 null 表示"全部"：1 是有效值，不能被当成"没选"
function typeLabel(value) {
  const hit = MODEL_TYPES.find((item) => item.value === value)
  return hit ? hit.label : '—'
}

function typeTag(value) {
  if (value === 1) return 'primary'
  if (value === 2) return 'success'
  if (value === 3) return 'warning'
  return 'info'
}

function numOrDash(value) {
  return value === null || value === undefined ? '—' : value
}

async function loadRows() {
  loading.value = true
  try {
    const res = await getModelPage({ ...query })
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
  query.modelType = null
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

// ---------------------------- 新增 / 编辑
const formVisible = ref(false)
const saving = ref(false)
const formRef = ref()
const form = reactive(emptyForm())

function emptyForm() {
  return {
    id: null,
    modelName: '',
    modelCode: '',
    provider: 'dashscope',
    modelType: 1,
    baseUrl: '',
    apiKey: '',
    apiKeyMask: '',
    dimension: null,
    temperature: 0.7,
    topP: null,
    maxTokens: 2048,
    isDefault: 0,
    status: 0,
    remark: ''
  }
}

const rules = {
  modelName: [{ required: true, message: '请输入模型名称', trigger: 'blur' }],
  modelCode: [{ required: true, message: '请输入模型编码', trigger: 'blur' }],
  provider: [{ required: true, message: '请选择或输入厂商', trigger: 'change' }],
  modelType: [{ required: true, message: '请选择模型类型', trigger: 'change' }],
  apiKey: [{ required: true, message: '新增模型必须填写 API Key', trigger: 'blur' }]
}

/**
 * 打开表单：编辑时 Key 输入框必须留空
 *
 * 把 apiKeyMask 塞进输入框是最常见的错——保存时会把打码值当明文提交，
 * 后端加密后存进去，从此这个模型再也调不通了。
 */
function openForm(row) {
  Object.assign(form, emptyForm())
  if (row) {
    form.id = row.id
    form.modelName = row.modelName
    form.modelCode = row.modelCode
    form.provider = row.provider
    form.modelType = row.modelType
    form.baseUrl = row.baseUrl || ''
    form.apiKeyMask = row.apiKeyMask || ''
    form.dimension = row.dimension
    form.temperature = row.temperature
    form.topP = row.topP
    form.maxTokens = row.maxTokens
    form.isDefault = row.isDefault || 0
    form.status = row.status
    form.remark = row.remark || ''
  }
  formVisible.value = true
}

function resetForm() {
  // apiKeyMask 只用于编辑态展示提示，关窗即清，避免下次打开新表单还带着上一行的 Key
  Object.assign(form, emptyForm())
  formRef.value?.clearValidate()
}

async function handleSave() {
  await formRef.value.validate()
  saving.value = true
  try {
    const payload = {
      modelName: form.modelName,
      modelCode: form.modelCode,
      provider: form.provider,
      modelType: form.modelType,
      baseUrl: form.baseUrl || null,
      // 留空传 null：后端按"保持原值"处理；传空串会把 Key 清掉
      apiKey: form.apiKey ? form.apiKey : null,
      dimension: form.dimension,
      temperature: form.temperature,
      topP: form.topP,
      maxTokens: form.maxTokens,
      isDefault: form.isDefault,
      status: form.status,
      remark: form.remark || null
    }
    if (form.id) {
      await updateModel({ ...payload, id: form.id })
      ElMessage.success('已保存')
    } else {
      await createModel(payload)
      ElMessage.success('已新增')
    }
    formVisible.value = false
    loadRows()
    if (activeTab.value === 'scene') {
      loadScenes()
    }
  } finally {
    saving.value = false
  }
}

async function handleDelete(row) {
  await ElMessageBox.confirm(
    `确定删除模型「${row.modelName}」吗？被场景引用时需要先解绑。`,
    '提示',
    { type: 'warning' }
  )
  await deleteModel(row.id)
  ElMessage.success('已删除')
  loadRows()
}

// ---------------------------- 测试
/** 单独 loading：测试要 3~10 秒，锁整张表会让人以为页面卡死了 */
const testingId = ref(null)

async function handleTest(row) {
  testingId.value = row.id
  try {
    const res = await testModel(row.id)
    const result = res.data || {}
    // 用 alert 不用 ElMessage：失败原因可能很长（供应商原始报文），ElMessage 会截断
    await ElMessageBox.alert(
      result.message || (result.success ? '连通成功' : '测试失败，未返回原因'),
      result.success ? '连通成功' : '测试失败',
      {
        type: result.success ? 'success' : 'error',
        confirmButtonText: '知道了',
        dangerouslyUseHTMLString: false
      }
    )
  } finally {
    testingId.value = null
  }
}

// ---------------------------- 场景配置
const scenesLoading = ref(false)
const scenes = ref([])

async function loadScenes() {
  scenesLoading.value = true
  try {
    const res = await getScenes()
    scenes.value = res.data || []
  } finally {
    scenesLoading.value = false
  }
}

const bindVisible = ref(false)
const binding = ref(false)
const bindScene = ref({})
const bindCandidates = ref([])
const bindModelId = ref(null)

async function openBind(scene) {
  bindScene.value = scene
  bindModelId.value = null
  const res = await getSceneCandidates(scene.scene)
  bindCandidates.value = res.data || []
  if (bindCandidates.value.length === 0) {
    ElMessage.warning('没有可绑定的模型：同类型、启用且已配 Key 的模型都已绑定')
    return
  }
  bindVisible.value = true
}

async function handleBind() {
  if (!bindModelId.value) {
    ElMessage.warning('请选择要绑定的模型')
    return
  }
  binding.value = true
  try {
    await bindSceneModel({ scene: bindScene.value.scene, modelId: bindModelId.value })
    ElMessage.success('已绑定')
    bindVisible.value = false
    loadScenes()
  } finally {
    binding.value = false
  }
}

async function handleUnbind(scene, row) {
  await ElMessageBox.confirm(
    `确定把「${row.modelName}」从「${scene.label}」解绑吗？`,
    '提示',
    { type: 'warning' }
  )
  await unbindSceneModel(scene.scene, row.modelId)
  ElMessage.success('已解绑')
  loadScenes()
}

/**
 * 上移 / 下移：交换位置后整条链重排
 *
 * 必须提交**完整的** modelId 列表：只传被移动的那一个，后端无法判断
 * 它该插在哪里（中间有空位时更明显），排序会静默错乱。
 */
async function moveSceneModel(scene, index, delta) {
  const ids = scene.models.map((item) => item.modelId)
  const target = index + delta
  if (target < 0 || target >= ids.length) {
    return
  }
  const [moved] = ids.splice(index, 1)
  ids.splice(target, 0, moved)
  await sortSceneModels({ scene: scene.scene, modelIds: ids })
  loadScenes()
}

onMounted(() => {
  loadRows()
  loadScenes()
})
</script>

<style scoped>
.page { display: flex; flex-direction: column; gap: 12px; }
.tabs-card :deep(.el-tabs__header) { margin-bottom: 16px; }
.toolbar-row { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; margin-bottom: 12px; }
.filters { display: flex; gap: 10px; flex-wrap: wrap; }
.muted { color: #909399; }
.mono { font-family: Consolas, Monaco, monospace; font-size: 12px; }
.stat { font-size: 12px; color: #606266; }
.hint { margin-left: 10px; font-size: 12px; color: #909399; }
.tip { font-size: 12px; color: #909399; line-height: 1.5; }
.ml6 { margin-left: 6px; }
.pager { margin-top: 12px; display: flex; justify-content: flex-end; }
.scene-tip { font-size: 12px; color: #909399; line-height: 1.6; margin-bottom: 12px; }
.scene-list { display: flex; flex-direction: column; gap: 12px; }
.scene-card :deep(.el-card__header) { padding: 12px 16px; }
.scene-head { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.scene-name { font-weight: 600; }
.scene-code { margin-left: 8px; color: #909399; }
.scene-desc { font-size: 12px; color: #909399; margin-top: 4px; }
.option-code { float: right; }
</style>
