import request from './request'

/**
 * 公告接口
 *
 * 发布 / 下线是独立接口 changeNoticeStatus，不混进 updateNotice：
 * 编辑内容时带不上发布状态，从接口层面杜绝"改个错别字顺手把草稿发出去"。
 *
 * 注：早期这里放过两个 /biz/notice/** 的演示函数（验证网关透传用），
 * 业务模块未实现且无人调用，已随本模块重写一并移除。
 */

// 后台分页：params = { pageNum, pageSize, keyword, publishStatus, noticeType }
export function getNoticePage(params) {
  return request.get('/auth/notices', { params })
}

export function getNoticeDetail(id) {
  return request.get(`/auth/notices/${id}`)
}

// 新增（后端一律存为草稿）
export function createNotice(data) {
  return request.post('/auth/notices', data)
}

// 修改内容（不改发布状态）
export function updateNotice(id, data) {
  return request.put(`/auth/notices/${id}`, data)
}

/**
 * 发布 / 下线
 * @param {number} id 公告ID
 * @param {number} value 1 发布，2 下线
 */
export function changeNoticeStatus(id, value) {
  return request.put(`/auth/notices/${id}/status`, null, { params: { value } })
}

export function deleteNotice(id) {
  return request.delete(`/auth/notices/${id}`)
}

// 前台可见公告（已发布 + 有效期内），AI 助手页顶部横幅用
export function getPublishedNotices(limit = 5) {
  return request.get('/auth/notices/published', { params: { limit } })
}
