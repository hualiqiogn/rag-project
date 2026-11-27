package com.qidianit.rag.ai.vo;

import lombok.Data;

/**
 * 会话活跃度统计（按天聚合 chat_session + chat_message）
 *
 * <p>一天一行：新建会话数、有消息的会话数、消息总数。
 * 区分"新建"和"活跃"很关键——只统计新建会漏掉老会话的持续使用。
 *
 * @author 戴着假发的程序员
 */
@Data
public class SessionStatsVO {

    /** 日期 yyyy-MM-dd */
    private String date;

    /** 当天新建会话数 */
    private Long newSessions;

    /** 当天有消息的会话数（去重） */
    private Long activeSessions;

    /** 当天消息条数（用户 + 助手） */
    private Long messages;
}
