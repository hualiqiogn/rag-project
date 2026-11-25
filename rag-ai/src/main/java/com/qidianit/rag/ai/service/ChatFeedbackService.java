package com.qidianit.rag.ai.service;

import com.qidianit.rag.ai.dto.FeedbackRequest;

/**
 * 消息反馈服务
 *
 * <p>反馈是"让用户成为最后一道审核"：机器审核（L1/L2）拦得住结构错误和明显幻觉，
 * 拦不住"答得没毛病但不是用户想要的"——这类信号只有用户反馈能提供，
 * 沉淀下来就是天然的评测集。
 *
 * @author 戴着假发的程序员
 */
public interface ChatFeedbackService {

    /**
     * 提交（或修改）一条反馈
     *
     * <p>同一人对同一消息只有一条记录：改主意走 UPDATE。点赞时强制清空 reason——
     * 先踩（"答非所问"）再改赞，reason 还留着的话，差评原因分布里就多了一条
     * 不属于差评的数据。
     *
     * @param request 会话 ID、消息 ID、评价、原因
     * @param userId  当前登录用户
     */
    void submit(FeedbackRequest request, Long userId);
}
