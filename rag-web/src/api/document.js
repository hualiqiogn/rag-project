import request from './request'

/**
 * 文档接口
 *
 * 后端是 rag-ingest(8084)，网关前缀 /api/ingest/**。
 * 查询（列表、详情）与上传在这里；删除、重新解析还没有接口，前端不要先埋按钮。
 */

// 分页：params = { kbId, docName, status, pageNum, pageSize }
// kbId 必传；status 传 null 表示"全部"
export function getDocumentPage(params) {
  return request.get('/ingest/document/page', { params })
}

// 详情：返回体里没有 file_path（存储对象 key 不下发浏览器）
export function getDocumentDetail(id) {
  return request.get(`/ingest/document/${id}`)
}

/**
 * 上传文档（multipart 表单）
 *
 * 响应里的 dedup=true 表示秒传命中：文件此前已存在，服务端没有重复存储。
 * 注意不要手动设 Content-Type：axios 遇到 FormData 会自动带上
 * multipart 边界（boundary），手动覆盖反而会把 boundary 顶掉，后端解析直接失败。
 * 50MB 上限下默认 30 秒超时可能不够，单独放宽到 120 秒。
 *
 * @param kbId 目标知识库 id，页面从路由 query 取
 * @param file 原始 File 对象
 * @param onUploadProgress axios 进度回调（e.loaded / e.total），供页面画进度条；可传 null
 */
export function uploadDocument(kbId, file, onUploadProgress) {
  const formData = new FormData()
  formData.append('kbId', kbId)
  formData.append('file', file)
  return request.post('/ingest/document/upload', formData, {
    timeout: 120000,
    onUploadProgress
  })
}

/**
 * 批量查处理进度（轮询）
 *
 * 入参是逗号分隔的 id 串：后端故意用 String 接再自己拆，一个脏 id 不会让整页报错。
 * 返回的每一项含 status / statusName / progress / chunkCount / errorMsg，
 * 状态中文名与进度都由后端算好，前端只管画。
 *
 * @param {Array<number|string>} ids 当前页文档 id
 */
export function getDocProgress(ids) {
  return request.get('/ingest/document/progress', {
    params: { ids: (ids || []).join(',') }
  })
}

/**
 * 触发文档入库（异步）
 *
 * 接口立即返回（任务已入队），真正的处理在服务端线程池里跑，
 * 进度要靠 getDocProgress 轮询。不是 GET：这是写操作，会被浏览器缓存/预取。
 *
 * @param {number} id 文档 id
 */
export function startDocIndex(id) {
  return request.post(`/ingest/document/${id}/index`)
}

/**
 * 人工重试：把失败态的文档重置为待处理（清空 error_msg、删掉残留块）
 *
 * 只重置不自动重跑，调用方需要再调一次 startDocIndex。
 *
 * @param {number} id 文档 id
 */
export function retryDocIndex(id) {
  return request.post(`/ingest/document/${id}/retry`)
}

/**
 * 分块预览：按块序号升序返回，不含向量（1024 维展开约 10KB/块，前端用不上）
 *
 * @param {number} id 文档 id
 */
export function getDocChunks(id) {
  return request.get(`/ingest/document/${id}/chunks`)
}
