package com.qidianit.rag.ai.vo;

import lombok.Data;

import java.util.List;

/**
 * 统计总览（数据只有两张表：ai_call_log 调用明细 + chat_message 业务结果）
 *
 * <p>不建统计中间表——数据量到百万行之前，聚合查询都在毫秒级，
 * 提前建表是过度设计。等真慢了再考虑物化，届时的口径也跑不出这 12 个字段。
 *
 * @author 戴着假发的程序员
 */
@Data
public class OverviewVO {

    /** 今日提问数（chat_message 用户消息） */
    private Long todayQuestions;

    /** 累计提问数 */
    private Long totalQuestions;

    /** 今日 token 消耗（ai_call_log 合计） */
    private Long todayTokens;

    /** 累计 token 消耗 */
    private Long totalTokens;

    /** 今日模型调用次数 */
    private Long todayCalls;

    /** 累计模型调用次数 */
    private Long totalCalls;

    /** 今日失败调用次数 */
    private Long todayFailCalls;

    /** 失败率 0~1（今日）；无调用时为 0 */
    private Double failRate;

    /** 平均调用耗时（毫秒，累计口径） */
    private Long avgCostMillis;

    /** 知识问答回答条数（kb_qa 且成功的 assistant 消息） */
    private Long kbQaCount;

    /** 无引用回答条数（kb_qa 但没召回到内容——"明明入库了却查不到"的量化） */
    private Long noAnswerCount;

    /** 检索命中率 0~1 = (kbQa - noAnswer) / kbQa；kbQa 为 0 时给 0 */
    private Double hitRate;

    /** 调用次数 TOP 模型（已按 calls 倒序，≤5 条） */
    private List<TopModelVO> topModels;
}
