package com.qidianit.rag.ai.vo;

import lombok.Data;

/**
 * 单日趋势点
 *
 * <p>后端已把缺失日期补零（库里当天没数据也返回一行），前端按返回顺序画即可，
 * 不要再自己补日期——两处各补一半是经典的对不齐事故。
 *
 * @author 戴着假发的程序员
 */
@Data
public class TrendVO {

    /** 日期，yyyy-MM-dd */
    private String date;

    /** 当日提问数（chat_message 用户消息） */
    private Long questions;

    /** 当日模型调用次数（ai_call_log） */
    private Long calls;

    /** 当日 token 消耗 */
    private Long tokens;

    /** 当日失败调用次数 */
    private Long failCalls;
}
