package com.qidianit.rag.ai.controller;

import com.qidianit.rag.ai.dto.ChatRequest;
import com.qidianit.rag.ai.interceptor.UserContext;
import com.qidianit.rag.ai.service.ChatService;
import com.qidianit.rag.ai.vo.ChatAnswerVO;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.result.R;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 问答接口：同步 /chat 与流式 /chat/stream 并存
 *
 * <p><b>同步版</b>是请求挂到模型返回为止，前端用 loading 气泡等；
 * <b>流式版</b>把第一个字的出现时间从"生成完"提前到"首块到达"（通常 &lt;1s），
 * 感知等待时间降一个量级——总时长没变，变的是"开始有反馈"的时刻。
 * 两个端点形状不同，不要试图用同一个端点兼容。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/ai")
public class ChatController {

    /** 提问长度上限，与 ChatRequest 的 @Size(max) 保持同一口径 */
    private static final int MAX_QUESTION_LENGTH = 2000;

    private final ChatService chatService;

    /**
     * SSE 专用线程池：流式问答必须先返回 emitter（响应头才写得出去），
     * 生成过程在别的线程推事件——不能占着 Tomcat 工作线程等到流结束
     */
    private final ThreadPoolTaskExecutor sseExecutor;

    public ChatController(ChatService chatService,
                          @Qualifier("sseExecutor") ThreadPoolTaskExecutor sseExecutor) {
        this.chatService = chatService;
        this.sseExecutor = sseExecutor;
    }

    /**
     * 提问（同步）
     *
     * <p>必传/非空的兜底判断在 Service 里逐条做（文案更具体）；
     * 长度上限走 {@code @Size} + {@code @Valid}，由 common 的全局异常处理器
     * 统一转成 R 结构——两层各管一段，互不重叠。
     *
     * @param request 会话 ID、提问、可选知识库 ID
     * @return 回答正文、引用列表、token 用量、耗时
     */
    @PostMapping("/chat")
    public R<ChatAnswerVO> chat(@Valid @RequestBody ChatRequest request) {
        return R.ok(chatService.chat(request));
    }

    /**
     * 提问（流式，SSE）
     *
     * <p><b>为什么是 GET + 参数而不是 POST + body</b>：不是妥协，是解耦。
     * POST + JSON body 和 SseEmitter 组合时，Spring MVC 的参数解析与事件流的
     * Content-Type 容易打架（text/event-stream 响应里混 request body 是反模式）。
     * GET + query 参数让 SSE 语义干净；问题文本可能有特殊字符，前端 encodeURIComponent 即可。
     *
     * <p><b>userId 必须在控制器线程解析</b>：流式跑在 sseExecutor 的异步线程里，
     * UserContext 的 ThreadLocal 在那边是空的，赶在提交任务前取好传下去。
     *
     * <p>事件序列：start → delta* → done / error，见 {@code ChatService#streamChat}。
     *
     * @param sessionId 会话业务 ID
     * @param question  提问原文
     * @param kbId      限定知识库，可空 = 全部知识库
     * @param modelId   指定模型，可空 = 按场景配置顺序（含降级）
     * @return SSE 流
     */
    @GetMapping("/chat/stream")
    public SseEmitter stream(@RequestParam String sessionId,
                             @RequestParam String question,
                             @RequestParam(required = false) Long kbId,
                             @RequestParam(required = false) Long modelId) {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录或登录已过期");
        }
        // GET 参数不走 @Valid，同步链路的 2000 字上限在这里补上——
        // 否则超长问题会一路进 embedding 和 Prompt，白白烧 token 还可能撑爆上下文。
        if (question == null || question.isBlank()) {
            throw new BizException(400, "提问内容不能为空");
        }
        if (question.length() > MAX_QUESTION_LENGTH) {
            throw new BizException(400, "提问内容过长，请控制在 " + MAX_QUESTION_LENGTH + " 字以内");
        }
        // 超时 0 = 永不超时：生成时长不可控，真正的看门狗是网关里的流式超时配置
        SseEmitter emitter = new SseEmitter(0L);
        ChatRequest request = new ChatRequest();
        request.setSessionId(sessionId);
        request.setQuestion(question);
        request.setKbId(kbId);
        request.setModelId(modelId);
        // 线程池满走 AbortPolicy：抛 RejectedExecutionException 由全局异常处理器转 500，
        // 前端立刻看到"繁忙"——比永远转圈诚实
        sseExecutor.execute(() -> chatService.streamChat(request, userId, emitter));
        return emitter;
    }
}
