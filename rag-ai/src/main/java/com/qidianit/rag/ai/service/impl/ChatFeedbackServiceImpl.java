package com.qidianit.rag.ai.service.impl;

import com.qidianit.rag.ai.dto.FeedbackRequest;
import com.qidianit.rag.ai.entity.ChatFeedback;
import com.qidianit.rag.ai.entity.ChatMessage;
import com.qidianit.rag.ai.mapper.ChatFeedbackMapper;
import com.qidianit.rag.ai.mapper.ChatMessageMapper;
import com.qidianit.rag.ai.service.ChatFeedbackService;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 消息反馈服务实现
 *
 * <p><b>防刷核心是三重归属校验</b>：sessionId + messageId + userId 对不上就 404。
 * 没有它，登录用户可以拿脚本给任何 messageId 批量点踩——统计大屏直接被投毒。
 * 校验做在 SQL 的 where 里（见 ChatMessageMapper），一步到位不留半截窗口。
 *
 * <p>本服务不做 @Transactional：最多两条 SQL（查 + 插/改），
 * 且第二条失败时用户重试即可，加事务只会多占一个连接。
 *
 * @author 戴着假发的程序员
 */
@Service
public class ChatFeedbackServiceImpl implements ChatFeedbackService {

    private static final Logger log = LoggerFactory.getLogger(ChatFeedbackServiceImpl.class);

    /** 评价：赞 */
    private static final int RATING_LIKE = 1;

    /** 评价：踩 */
    private static final int RATING_DISLIKE = 2;

    private final ChatFeedbackMapper chatFeedbackMapper;

    private final ChatMessageMapper chatMessageMapper;

    public ChatFeedbackServiceImpl(ChatFeedbackMapper chatFeedbackMapper,
                                   ChatMessageMapper chatMessageMapper) {
        this.chatFeedbackMapper = chatFeedbackMapper;
        this.chatMessageMapper = chatMessageMapper;
    }

    /**
     * 提交（或修改）一条反馈
     *
     * @param request 会话 ID、消息 ID、评价、原因
     * @param userId  当前登录用户
     */
    @Override
    public void submit(FeedbackRequest request, Long userId) {
        int rating = request.getRating() == null ? 0 : request.getRating();
        if (rating != RATING_LIKE && rating != RATING_DISLIKE) {
            throw new BizException(400, "评价只能是 1 赞或 2 踩");
        }
        // 归属三重校验：查不到当不存在（404 而不是 403——不向探测者确认"这条消息存在"）
        ChatMessage message = chatMessageMapper.getByIdAndSessionAndUser(
                request.getMessageId(), request.getSessionId(), userId);
        if (message == null) {
            throw new BizException(404, "消息不存在或已失效");
        }

        // 赞时清空原因：先踩再改赞，老原因不能留在赞的记录里污染差评分布
        String reason = rating == RATING_DISLIKE
                ? (request.getReason() == null || request.getReason().isBlank()
                        ? null : request.getReason().trim())
                : null;

        ChatFeedback existing = chatFeedbackMapper.getByMessageAndUser(request.getMessageId(), userId);
        if (existing == null) {
            ChatFeedback feedback = new ChatFeedback();
            // session_id 用消息实体上的，不信任入参——归属校验已经证明两者一致，但写库要写源头值
            feedback.setMessageId(message.getId());
            feedback.setSessionId(message.getSessionId());
            feedback.setUserId(userId);
            feedback.setRating(rating);
            feedback.setReason(reason);
            chatFeedbackMapper.saveFeedback(feedback);
            log.info("反馈新增：messageId={}，userId={}，rating={}", message.getId(), userId, rating);
            return;
        }

        ChatFeedback patch = new ChatFeedback();
        patch.setId(existing.getId());
        patch.setRating(rating);
        patch.setReason(reason);
        chatFeedbackMapper.updateFeedback(patch);
        log.info("反馈更新：messageId={}，userId={}，rating={}（原 rating={}）",
                message.getId(), userId, rating, existing.getRating());
    }
}
