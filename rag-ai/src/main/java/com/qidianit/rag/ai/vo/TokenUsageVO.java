package com.qidianit.rag.ai.vo;

import lombok.Data;

/**
 * 本次回答的 token 消耗
 *
 * <p>三个数都来自模型返回的 {@code usage}，不做估算：估算值用来做计费和
 * "上下文长度控制"会失真。没调用模型（比如召回为空直接兜底）时三项都是 0，
 * 前端据此显示"本次未调用模型"而不是 0 tokens。
 *
 * @author 戴着假发的程序员
 */
@Data
public class TokenUsageVO {

    /** 输入 token（系统提示 + 上下文 + 历史 + 提问） */
    private Integer promptTokens;

    /** 输出 token（回答正文） */
    private Integer completionTokens;

    /** 合计 token */
    private Integer totalTokens;

    /**
     * 全 0 的用量，用于"没有真正调用模型"的分支
     *
     * @return 三项均为 0 的用量对象
     */
    public static TokenUsageVO empty() {
        TokenUsageVO usage = new TokenUsageVO();
        usage.setPromptTokens(0);
        usage.setCompletionTokens(0);
        usage.setTotalTokens(0);
        return usage;
    }
}
