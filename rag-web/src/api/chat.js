import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '../router'
import request, { refreshAccessTokenForStream } from './request'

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
 * 后端先做意图分流（kb_qa / chitchat / oos / clarify），只有 kb_qa 走完整 RAG：
 * 「指代改写 → 问句向量化 → pgvector 检索 → 拼 Prompt → 大模型生成 → 落库」，
 * 澄清（clarify）不调模型，闲聊/超范围不检索只生成，所以整体仍要给足超时。
 * 回答是 Markdown 原文，渲染前必须 DOMPurify 消毒。
 *
 * 返回 {
 *   answer, references, modelCode,
 *   usage:{promptTokens,completionTokens,totalTokens}, costMillis,
 *   intent,          // 本次提问的意图：kb_qa/chitchat/oos/clarify
 *   rewrittenQuery,  // 改写后用于检索的问题；未改写为 null（可显示"我理解的问题是……"）
 *   clarify,         // 澄清反问文案，只有 intent=clarify 时有值
 *   clarifyOptions   // 澄清候选问题（完整问题），点一下直接发送
 * }
 * references 为空说明知识库没召回到内容，此时 usage 三项全 0（后端没有调用模型）。
 * modelCode 是**实际答话**的模型：降级之后它可能不是下拉里选中的那个，
 * 界面上的"由 XX 生成"必须以它为准。
 *
 * @param {{sessionId: string, question: string, kbId?: number|null, modelId?: number|null}} data
 *        kbId 为 null 表示全部知识库；modelId 为 null 表示按场景配置的默认顺序（含降级）
 */
export function chat(data) {
  return request.post('/ai/chat', data, { timeout: 120000 })
}

/**
 * 提交消息反馈（点赞 / 点踩）
 *
 * 幂等：同一条消息反复提交只有一条记录，改主意（踩→赞）后端走 UPDATE。
 * 点赞时不用传 reason——后端会强制清空，避免历史踩的原因污染赞的数据。
 *
 * @param {{sessionId: string, messageId: number, rating: 1|2, reason?: string}} data
 *        rating：1 赞 2 踩；reason 仅点踩时有意义（四个预设原因之一 + 可选补充文字）
 */
export function submitFeedback(data) {
  return request.post('/ai/feedback', data)
}

/**
 * 流式提问（SSE，fetch + ReadableStream，不用 EventSource）
 *
 * 为什么不用 EventSource：它不支持自定义 Header（带不了 Authorization Token）。
 * 为什么不用 axios：axios 把响应当整体消费，拿不到逐块到达的流。
 * fetch + resp.body.getReader() 是浏览器原生读流姿势。
 *
 * 事件契约（GET /api/ai/chat/stream，text/event-stream）：
 * - start {message}              连接建立、开始检索
 * - delta {t}                    增量文本，逐块追加
 * - done {messageId,answer,intent,references,usage{...},auditStatus,auditReason,
 *         retrieval,clarifyOptions,modelCode,costMillis}
 *                                完整答案（用它整体覆盖气泡，防丢块）
 * - error {message}              生成失败；此前收到的 delta 依然有效
 *
 * 两条语义：澄清/兜底路径没有 delta，只有一个 done；done.answer 是最终答案。
 *
 * 解析要点：
 * - TextDecoder 必须带 {stream:true}，否则中文多字节被分包截断就乱码
 * - SSE 按空行（\n\n）切事件，最后一段可能是被分包切成半个事件，pop() 出来留到下一轮
 * - 每块 JSON.parse 单独 try/catch：一个坏块不该杀掉整个流
 * - !resp.ok 时按后端 R{code,msg} 抛错；401 清 token 跳登录
 *
 * @param {{sessionId: string, question: string, kbId?: number|null, modelId?: number|null}} params
 * @param {{onStart?: Function, onDelta?: Function, onDone?: Function, onError?: Function}} handlers
 *        四个可选回调，按事件名分发
 * @param {AbortSignal} [signal] 停止生成的取消信号；调用方持有 AbortController
 * @returns {Promise<void>} 流正常结束 resolve；网络/HTTP 错误 reject
 *          （AbortError 原样向上抛，调用方据此区分"已停止"与"失败"）
 */
export async function chatStream(params, handlers = {}, signal, retried = false) {
  const query = new URLSearchParams()
  query.set('sessionId', params.sessionId)
  query.set('question', params.question)
  if (params.kbId !== undefined && params.kbId !== null) {
    query.set('kbId', params.kbId)
  }
  if (params.modelId !== undefined && params.modelId !== null) {
    query.set('modelId', params.modelId)
  }
  const token = localStorage.getItem('rag_token')
  const resp = await fetch(`/api/ai/chat/stream?${query.toString()}`, {
    method: 'GET',
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    signal
  })

  if (resp.status === 401 && !retried) {
    // fetch 不走 axios 拦截器：SSE 建连 401 时走同一套续期逻辑并重放一次。
    // retried 保证刷新后仍 401 时直接落到下面的登出分支，不会无限重试。
    try {
      await refreshAccessTokenForStream()
      return chatStream(params, handlers, signal, true)
    } catch {
      throw new Error('登录已过期，请重新登录')
    }
  }

  if (!resp.ok) {
    // 后端错误统一是 R{code,msg}；SSE 建立失败也要给人话
    let msg = `请求失败（${resp.status}）`
    try {
      const r = await resp.json()
      if (r && r.msg) {
        msg = r.msg
      }
    } catch {
      // 响应体不是 JSON 时用默认文案
    }
    if (resp.status === 401) {
      localStorage.removeItem('rag_token')
      ElMessage.error('登录已过期，请重新登录')
      router.push('/login')
    }
    throw new Error(msg)
  }
  if (!resp.body) {
    throw new Error('当前浏览器不支持流式响应')
  }

  const reader = resp.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  /** 解析一个完整事件块并分发：event: 行定事件名，data: 行（可多行）定载荷 */
  const dispatch = (raw) => {
    let event = 'message'
    const dataLines = []
    for (const line of raw.split('\n')) {
      if (line.startsWith('event:')) {
        event = line.slice(6).trim()
      } else if (line.startsWith('data:')) {
        dataLines.push(line.slice(5).trim())
      }
    }
    if (!dataLines.length) {
      return
    }
    let payload
    try {
      payload = JSON.parse(dataLines.join('\n'))
    } catch {
      return
    }
    if (event === 'start' && handlers.onStart) {
      handlers.onStart(payload)
    } else if (event === 'delta' && handlers.onDelta) {
      handlers.onDelta(payload)
    } else if (event === 'done' && handlers.onDone) {
      handlers.onDone(payload)
    } else if (event === 'error' && handlers.onError) {
      handlers.onError(payload)
    }
  }

  // 读流循环：decode 带 stream:true（中文不乱码），\n\n 切事件，半包留 buffer
  for (;;) {
    const { done, value } = await reader.read()
    if (done) {
      break
    }
    buffer += decoder.decode(value, { stream: true })
    const parts = buffer.split('\n\n')
    buffer = parts.pop()
    parts.forEach(dispatch)
  }
  if (buffer.trim()) {
    dispatch(buffer)
  }
}

/** 便捷封装：带自动 AbortController 的流式调用，返回 { result, controller } */
export function createChatStream(params, handlers) {
  const controller = new AbortController()
  const result = chatStream(params, handlers, controller.signal)
  return { result, controller }
}
