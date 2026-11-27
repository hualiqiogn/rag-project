<template>
  <div class="scene-manage">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <div>
            <span class="title">场景模型配置</span>
            <span class="subtitle">每个场景按顺序降级调用：第 1 个是主模型，失败后自动切下一个</span>
          </div>
          <el-button :icon="Refresh" @click="loadScenes">刷新</el-button>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon class="tip">
        向量化场景不降级——换向量模型会让已入库的向量全部失真，所以只取排第 1 的模型。
        模型未配置 Key 时即使绑定了也不会参与调用，列表中会标注。
      </el-alert>

      <div v-loading="loading" class="scene-grid">
        <el-card v-for="scene in scenes" :key="scene.scene" shadow="hover" class="scene-card">
          <template #header>
            <div class="scene-head">
              <div>
                <span class="scene-name">{{ scene.label }}</span>
                <el-tag size="small" class="ml6">{{ typeLabel(scene.modelType) }}</el-tag>
                <div class="scene-code mono">{{ scene.scene }}</div>
              </div>
              <el-button v-if="canEdit" size="small" type="primary" :icon="Plus"
                         @click="openBind(scene)">绑定模型</el-button>
            </div>
          </template>

          <div class="scene-desc">{{ scene.description }}</div>

          <el-table v-if="scene.models && scene.models.length" :data="scene.models" size="small" border>
            <el-table-column label="顺序" width="60" align="center">
              <template #default="{ $index }">
                <el-tag v-if="$index === 0" type="success" size="small">主</el-tag>
                <span v-else>{{ $index + 1 }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="modelName" label="模型名称" min-width="120" />
            <el-table-column prop="modelCode" label="调用编码" min-width="140" />
            <el-table-column label="Key" width="90" align="center">
              <template #default="{ row }">
                <el-tag :type="row.hasKey ? 'success' : 'warning'" size="small">
                  {{ row.hasKey ? '已配置' : '未配置' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column v-if="canEdit" label="操作" width="130" align="center">
              <template #default="{ row, $index }">
                <el-button link type="primary" :disabled="$index === 0"
                           @click="move(scene, $index, -1)">上移</el-button>
                <el-button link type="primary" :disabled="$index === scene.models.length - 1"
                           @click="move(scene, $index, 1)">下移</el-button>
                <el-button link type="danger" @click="unbind(scene, row)">解绑</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-empty v-else description="未绑定模型，调用时会直接报错" :image-size="50" />
        </el-card>
      </div>
    </el-card>

    <el-dialog v-model="bindVisible" :title="`绑定模型到「${bindScene.label || ''}」`" width="520px">
      <el-select v-model="bindModelId" filterable placeholder="选择模型" style="width: 100%">
        <el-option v-for="m in candidates" :key="m.id"
                   :label="`${m.modelName} (${m.modelCode})`" :value="m.id">
          <span>{{ m.modelName }}</span>
          <span class="option-code">{{ m.modelCode }}</span>
        </el-option>
      </el-select>
      <div class="dialog-hint">只列出同类型、启用中、且尚未绑定到该场景的模型。</div>
      <template #footer>
        <el-button @click="bindVisible = false">取消</el-button>
        <el-button type="primary" :loading="bindLoading" @click="confirmBind">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'
import {
  getScenes, getSceneCandidates, bindSceneModel, unbindSceneModel, sortSceneModels
} from '../../api/model'

const userStore = useUserStore()
const canEdit = computed(() => userStore.hasPerm('ai:scene:edit'))

const loading = ref(false)
const scenes = ref([])
const bindVisible = ref(false)
const bindScene = ref({})
const bindModelId = ref(null)
const candidates = ref([])
const bindLoading = ref(false)

const typeLabel = (type) => ({ 1: '对话', 2: '向量', 3: '重排' }[type] || '未知')

async function loadScenes() {
  loading.value = true
  try {
    const res = await getScenes()
    scenes.value = res.data || []
  } catch (e) {
    ElMessage.error('加载场景失败：' + (e.message || '未知错误'))
  } finally {
    loading.value = false
  }
}

async function openBind(scene) {
  bindScene.value = scene
  bindModelId.value = null
  try {
    const res = await getSceneCandidates(scene.scene)
    candidates.value = res.data || []
    bindVisible.value = true
  } catch (e) {
    ElMessage.error('加载候选模型失败：' + (e.message || '未知错误'))
  }
}

async function confirmBind() {
  if (!bindModelId.value) {
    ElMessage.warning('请选择模型')
    return
  }
  bindLoading.value = true
  try {
    await bindSceneModel({ scene: bindScene.value.scene, modelId: bindModelId.value })
    ElMessage.success('绑定成功')
    bindVisible.value = false
    await loadScenes()
  } catch (e) {
    ElMessage.error('绑定失败：' + (e.message || '未知错误'))
  } finally {
    bindLoading.value = false
  }
}

async function unbind(scene, row) {
  try {
    await ElMessageBox.confirm(`确定解绑「${row.modelName}」吗？`, '提示', { type: 'warning' })
    await unbindSceneModel(scene.scene, row.modelId)
    ElMessage.success('已解绑')
    await loadScenes()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      ElMessage.error('解绑失败：' + (e.message || '未知错误'))
    }
  }
}

async function move(scene, index, delta) {
  const models = [...scene.models]
  const target = index + delta
  if (target < 0 || target >= models.length) {
    return
  }
  ;[models[index], models[target]] = [models[target], models[index]]
  try {
    await sortSceneModels({
      scene: scene.scene,
      modelIds: models.map((m) => m.modelId)
    })
    await loadScenes()
  } catch (e) {
    ElMessage.error('调整顺序失败：' + (e.message || '未知错误'))
  }
}

onMounted(loadScenes)
</script>

<style scoped>
.card-header { display: flex; align-items: center; justify-content: space-between; }
.title { font-size: 16px; font-weight: 600; }
.subtitle { margin-left: 12px; color: #909399; font-size: 12px; }
.tip { margin-bottom: 16px; }
.scene-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(480px, 1fr)); gap: 14px; }
.scene-head { display: flex; align-items: center; justify-content: space-between; }
.scene-name { font-size: 15px; font-weight: 600; }
.scene-code { margin-top: 4px; color: #909399; font-size: 12px; }
.scene-desc { margin-bottom: 10px; color: #606266; font-size: 12px; }
.ml6 { margin-left: 6px; }
.mono { font-family: monospace; }
.option-code { float: right; color: #909399; font-size: 12px; }
.dialog-hint { margin-top: 8px; color: #909399; font-size: 12px; }
</style>
