package com.qidianit.rag.ai.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 无答案问题 TOP 条目：召回了 0 块的知识问答，按问题文本聚合
 *
 * <p>运营视角这是最有价值的一份清单——用户反复问而库里有不出答案的问题，
 * 要么补文档、要么优化分块，比看大盘数字有用得多。
 *
 * @author 戴着假发的程序员
 */
@Data
public class NoAnswerVO {

    /** 用户提问原文（同文案聚合：文案相同 = 同一个问题） */
    private String question;

    /** 被问到的次数 */
    private Long askCount;

    /** 最近一次提问时间 */
    private LocalDateTime lastAskTime;
}
