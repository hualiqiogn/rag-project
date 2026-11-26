package com.qidianit.rag.ai.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 会话管理 VO（管理端跨用户视角）
 *
 * <p>与用户侧 {@link SessionVO} 的区别：不带"我的会话"归属前提，
 * 多了 {@code userId} 与 {@code deleted}——管理员要能看到所有用户的会话、
 * 也要能筛出已删除的（排查"误删后数据还在不在"）。
 *
 * @author 戴着假发的程序员
 */
@Data
public class AdminSessionVO {

    /** 会话业务 ID（UUID） */
    private String sessionId;

    /** 所属用户 ID */
    private Long userId;

    /** 会话标题，取首条提问前 20 字 */
    private String title;

    /** 消息条数（冗余列） */
    private Integer messageCount;

    /** 最后一条消息时间 */
    private LocalDateTime lastMessageTime;

    /** 逻辑删除：0 未删 1 已删 */
    private Integer deleted;

    private LocalDateTime createTime;
}
