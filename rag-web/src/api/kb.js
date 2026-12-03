import request from './request'

/**
 * 知识库管理接口
 *
 * 后端是 rag-ingest(8084)，网关前缀 /api/ingest/**，
 * 与采集管理同一条路由，不需要改 Nacos。
 *
 * 注意 PUT 的地址里没有 id：后端约定为 PUT /ingest/kb，id 放在请求体里。
 */

// 分页列表：params = { pageNum, pageSize, keyword, status }
export function getKbPage(params) {
  return request.get('/ingest/kb/page', { params })
}

export function createKb(data) {
  return request.post('/ingest/kb', data)
}

// 编辑：data 必须带 id
export function updateKb(data) {
  return request.put('/ingest/kb', data)
}

// 删除（逻辑删除；库内还有文档时后端返回 409）
export function deleteKb(id) {
  return request.delete(`/ingest/kb/${id}`)
}

// 启用中的知识库下拉（采集任务表单也在用同一个后端接口）
export function getKbOptions() {
  return request.get('/ingest/kb/options')
}

// ---------------- 成员授权 ----------------
// 授权入口在知识库列表页的"成员"按钮（弹窗），读写都挂在 /ingest/kb/{kbId}/members 下

// 成员列表（创建者排最前）
export function getKbMembers(kbId) {
  return request.get(`/ingest/kb/${kbId}/members`)
}

// 添加成员：data = { userId, memberName, memberRole }，角色只有 editor / viewer
export function addKbMember(kbId, data) {
  return request.post(`/ingest/kb/${kbId}/members`, data)
}

// 移除成员（创建者不可移除，后端 400 拦）
export function removeKbMember(kbId, userId) {
  return request.delete(`/ingest/kb/${kbId}/members/${userId}`)
}
