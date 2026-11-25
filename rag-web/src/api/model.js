import request from './request'

/**
 * 大模型管理与场景配置接口
 *
 * 后端是 rag-ai(8083)，网关前缀 /api/ai/**，StripPrefix=1 后下游仍是 /ai/**。
 * 模型管理的路径是 /ai/models，场景配置是 /ai/scenes，两条互不重叠。
 *
 * 一条贯穿全文件的约定：**前端只碰明文 Key，密文永远不落地到浏览器**。
 * 列表返回的是 apiKeyMask（sk-abc****wxyz），编辑时输入框留空表示"不改动原 Key"。
 */

/**
 * 分页列表
 *
 * 返回的每行都带 apiKeyMask 与 hasKey：hasKey=false 表示这条模型还没配 Key，
 * 此时它不会出现在任何场景的降级链里（后端 SQL 已过滤）。
 *
 * @param {{pageNum?: number, pageSize?: number, modelType?: number|null, keyword?: string}} params
 */
export function getModelPage(params) {
  return request.get('/ai/models', { params })
}

/**
 * 下拉选项（只返回启用且有 Key 的模型）
 *
 * @param {number|null} modelType 1 对话 2 向量 3 重排；不传表示全部
 */
export function getModelOptions(modelType) {
  return request.get('/ai/models/options', { params: { modelType } })
}

/**
 * 新增模型
 *
 * apiKey 必填且是明文，加密在后端做——前端加密没有任何意义，
 * 密钥一旦下发到浏览器就等于公开。
 *
 * @param {object} data ModelRequest
 */
export function createModel(data) {
  return request.post('/ai/models', data)
}

/**
 * 修改模型
 *
 * apiKey 留空（null / ''）表示保持原值不变；只有真填了新 Key 才覆盖。
 *
 * @param {object} data ModelRequest，必须带 id
 */
export function updateModel(data) {
  return request.put('/ai/models', data)
}

/**
 * 删除模型（逻辑删除）
 *
 * 模型被场景引用时后端返回 409，提示先去场景配置解绑。
 *
 * @param {number} id 主键
 */
export function deleteModel(id) {
  return request.delete(`/ai/models/${id}`)
}

/**
 * 连通性测试
 *
 * 同步调用，正常 3~5 秒返回；失败也是 HTTP 200 + success=false，
 * 所以调用方要看 data.success 而不是 try/catch。
 *
 * @param {number} id 主键
 */
export function testModel(id) {
  return request.post(`/ai/models/${id}/test`)
}

/**
 * 全部场景及其绑定的模型
 *
 * 每个场景的 models 已按 sort 升序，第 1 个就是当前生效的模型，
 * 后面的是降级备选。
 */
export function getScenes() {
  return request.get('/ai/scenes')
}

/**
 * 某场景可绑定但还没绑定的模型
 *
 * @param {string} scene chat / rewrite / audit / embedding / rerank
 */
export function getSceneCandidates(scene) {
  return request.get(`/ai/scenes/${scene}/candidates`)
}

/**
 * 绑定模型到场景（排在该场景最后）
 *
 * @param {{scene: string, modelId: number}} data
 */
export function bindSceneModel(data) {
  return request.post('/ai/scenes', data)
}

/**
 * 解绑
 *
 * @param {string} scene   场景编码
 * @param {number} modelId 模型主键
 */
export function unbindSceneModel(scene, modelId) {
  return request.delete(`/ai/scenes/${scene}/${modelId}`)
}

/**
 * 重排场景内顺序：传排好序的完整 modelId 列表，索引即新 sort
 *
 * @param {{scene: string, modelIds: number[]}} data
 */
export function sortSceneModels(data) {
  return request.put('/ai/scenes/sort', data)
}

/**
 * 取某场景已绑定的模型（对话页的模型下拉用）
 *
 * 取的是**场景绑定**而不是全部同类型模型：没绑到 chat 场景的模型
 * 就算配好了 Key 也不会参与到对话链路里，列在下拉中只会让用户选到一个
 * 后端马上报"不在可用列表"的选项。
 *
 * @param {string} scene 场景编码
 * @returns {Promise<Array>} 已按优先级排好的模型列表；场景不存在时为空数组
 */
export function getSceneModelList(scene) {
  return getScenes().then((res) => {
    const hit = (res.data || []).find((item) => item.scene === scene)
    return hit ? hit.models || [] : []
  })
}
