import request from './request'

/**
 * 采集管理接口
 *
 * 后端是 rag-ingest(8084)，网关前缀 /api/ingest/**，
 * 与已有的 /ingest/kb/options 同一条路由，不需要改 Nacos。
 */

// 任务分页：params = { pageNum, pageSize, keyword, sourceType }
export function getTaskPage(params) {
  return request.get('/ingest/crawl/tasks', { params })
}

export function createTask(data) {
  return request.post('/ingest/crawl/tasks', data)
}

export function updateTask(id, data) {
  return request.put(`/ingest/crawl/tasks/${id}`, data)
}

export function deleteTask(id) {
  return request.delete(`/ingest/crawl/tasks/${id}`)
}

// 立即执行：后端抢锁后异步跑，接口立刻返回
export function runTask(id) {
  return request.post(`/ingest/crawl/tasks/${id}/run`)
}

export function getTaskLogs(id, params) {
  return request.get(`/ingest/crawl/tasks/${id}/logs`, { params })
}

// 知识库下拉（已有接口，直接复用）
export function getKbOptions() {
  return request.get('/ingest/kb/options')
}
