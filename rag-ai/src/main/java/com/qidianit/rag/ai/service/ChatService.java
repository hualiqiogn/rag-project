package com.qidianit.rag.ai.service;

import com.qidianit.rag.ai.dto.ChatRequest;
import com.qidianit.rag.ai.vo.ChatAnswerVO;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 问答服务（RAG 的 "AG"：检索到的资料 + 大模型生成）
 *
 * <p>两条链路共享同一套分流与检索（prepareContext），改一处两边生效，
 * 不存在"流式版忘了改写"这种 bug：
 * <ul>
 *   <li>{@link #chat}：同步，请求挂到模型返回为止，一次性拿全答案；</li>
 *   <li>{@link #streamChat}：流式（SSE），首字 &lt;1s 可见，支持中途停止。</li>
 * </ul>
 *
 * @author 戴着假发的程序员
 */
public interface ChatService {

    /**
     * 同步问答：检索 → 拼 Prompt → 生成 → 审核 → 落库 → 返回
     *
     * @param request 会话 ID、提问、可选知识库 ID
     * @return 回答正文、引用列表、token 用量、耗时
     */
    ChatAnswerVO chat(ChatRequest request);

    /**
     * 流式问答：在当前线程阻塞执行，逐块往 emitter 推 SSE 事件
     *
     * <p>事件序列：{@code start}（已连接）→ {@code delta}*（增量文本）→
     * {@code done}（完整答案 + 引用 + 用量 + 审核 + 检索 trace）；
     * 失败时 {@code error}。澄清/兜底路径没有 delta，只有一个 done。
     *
     * <p>userId 由调用方（控制器线程）传入而不是在方法内取：
     * 流式跑在 SSE 专用线程池里，UserContext 的 ThreadLocal 在异步线程里是空的。
     *
     * <p>方法在流结束后才返回（调用方在独立的 sseExecutor 线程里调它）。
     *
     * @param request 会话 ID、提问、可选知识库 ID、可选模型 ID
     * @param userId  当前登录用户（控制器线程解析好传入）
     * @param emitter 已创建的 SseEmitter，事件与完成/异常都从这里出去
     */
    void streamChat(ChatRequest request, Long userId, SseEmitter emitter);
}
