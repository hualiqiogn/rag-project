package com.qidianit.rag.ai.controller;

import com.qidianit.rag.ai.dto.FeedbackRequest;
import com.qidianit.rag.ai.interceptor.UserContext;
import com.qidianit.rag.ai.service.ChatFeedbackService;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.result.R;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 消息反馈接口
 *
 * <p>反馈没有查询接口：用户自己的反馈状态随历史消息一起回显（MessageVO.myFeedback），
 * 管理端的差评统计属于计量模块，不混进这个端点。一个接口只服务一类调用方。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/ai")
public class ChatFeedbackController {

    private final ChatFeedbackService chatFeedbackService;

    public ChatFeedbackController(ChatFeedbackService chatFeedbackService) {
        this.chatFeedbackService = chatFeedbackService;
    }

    /**
     * 提交（或修改）反馈
     *
     * <p>幂等：同一条消息反复提交只有一条记录，改主意就是改记录。
     *
     * @param request 会话 ID、消息 ID、评价（1 赞 2 踩）、原因（点踩时）
     * @return 空数据，成功即可
     */
    @PostMapping("/feedback")
    public R<Void> feedback(@Valid @RequestBody FeedbackRequest request) {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录或登录已过期");
        }
        chatFeedbackService.submit(request, userId);
        return R.ok();
    }
}
