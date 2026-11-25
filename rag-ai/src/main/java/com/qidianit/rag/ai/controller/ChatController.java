package com.qidianit.rag.ai.controller;

import com.qidianit.rag.ai.dto.ChatRequest;
import com.qidianit.rag.ai.service.ChatService;
import com.qidianit.rag.ai.vo.ChatAnswerVO;
import com.qidianit.rag.common.result.R;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 问答接口
 *
 * <p><b>这一版是同步接口</b>：请求挂到模型返回为止，前端用 loading 气泡等。
 * 同步的好处是链路简单、错误能顺着 HTTP 状态回来；代价是长回答要等十几秒。
 * 流式（SSE）是下一步的事，两者接口形状不同，不要试图用同一个端点兼容。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/ai")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    /**
     * 提问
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
}
