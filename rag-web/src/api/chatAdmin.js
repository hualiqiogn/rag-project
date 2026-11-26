import request from './request'

/**
 * 会话/消息管理端接口（只读）
 *
 * 管理员复盘全库会话与消息用：跨用户、可筛选、可翻页，
 * 没有任何写接口——改别人的会话在管理场景里是审计红线。
 */

// 会话分页：params = { pageNum, pageSize, keyword, userId, deleted }
export function pageAdminSessions(params) {
  return request.get('/ai/admin/chat/sessions', { params })
}

// 消息分页：params = { pageNum, pageSize, sessionId, userId, msgRole, intent }
export function pageAdminMessages(params) {
  return request.get('/ai/admin/chat/messages', { params })
}
