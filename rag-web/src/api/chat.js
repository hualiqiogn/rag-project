import request from './request'

/**
 * AI 问答接口
 *
 * 后端是 rag-ai(8083)，网关前缀 /api/ai/**，StripPrefix=1 后下游仍是 /ai/**。
 * 所有接口都要登录态：网关校验 Token 后透传 X-User-Id，服务端按它做会话归属校验。
 *
 * 会话 ID 一律用 UUID（sessionId），不要拿自增 id 拼路径——那等于把"改数字看别人对话"
 * 的口子留在前端。
 */

/**
 * 新建会话
 *
 * 没有请求体：服务端生成 UUID 和默认标题「新会话」，首轮提问后标题才会变成问题摘要。
 * 返回 { sessionId, title, lastMessageTime, createTime }
 */
export function createSession() {
  return request.post('/ai/sessions')
}

/**
 * 会话列表（按最后消息时间倒序）
 *
 * @param {number} limit 最多条数，默认 50
 */
export function getSessions(limit = 50) {
  return request.get('/ai/sessions', { params: { limit } })
}

/**
 * 会话历史消息
 *
 * 助手消息带 references（引用卡片）与 token 用量；用户消息两者都为空。
 * createTime 是 "yyyy-MM-dd HH:mm:ss" 字符串，不是时间戳，别 new Date() 硬转。
 *
 * @param {string} sessionId 会话 UUID
 * @param {number} limit     最多条数，默认 200
 */
export function getSessionMessages(sessionId, limit = 200) {
  return request.get(`/ai/sessions/${sessionId}/messages`, { params: { limit } })
}

/**
 * 删除会话（逻辑删除，消息记录保留）
 *
 * @param {string} sessionId 会话 UUID
 */
export function deleteSession(sessionId) {
  return request.delete(`/ai/sessions/${sessionId}`)
}

/**
 * 提问（同步接口，不是 SSE）
 *
 * 后端走完「问句向量化 → pgvector 检索 → 拼 Prompt → 大模型生成 → 落库」才返回，
 * 所以要给足超时；回答是 Markdown 原文，渲染前必须 DOMPurify 消毒。
 *
 * 返回 { answer, references, modelCode, usage:{promptTokens,completionTokens,totalTokens}, costMillis }
 * references 为空说明知识库没召回到内容，此时 usage 三项全 0（后端没有调用模型）。
 * modelCode 是**实际答话**的模型：降级之后它可能不是下拉里选中的那个，
 * 界面上的"由 XX 生成"必须以它为淮。
 *
 * @param {{sessionId: string, question: string, kbId?: number|null, modelId?: number|null}} data
 *        kbId 为 null 表示全部知识库；modelId 为 null 表示按场景配置的默认顺序（含降级）
 */
export function chat(data) {
  return request.post('/ai/chat', data, { timeout: 120000 })
}
