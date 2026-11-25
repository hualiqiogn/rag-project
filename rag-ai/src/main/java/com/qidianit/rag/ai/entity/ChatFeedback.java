package com.qidianit.rag.ai.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 消息反馈实体（对应表 chat_feedback）
 *
 * <p><b>uk_msg_user(message_id, user_id) 一人一条</b>：用户先点踩又改赞，走 UPDATE
 * 而不是再插一条——统计"差评率"才不会被重复计数污染。业务层靠"先查后插/改"实现 upsert。
 *
 * <p>session_id 是冗余列：按会话统计反馈时免 join chat_message，空间换查询次数。
 *
 * @author 戴着假发的程序员
 */
@Data
public class ChatFeedback {

    private Long id;

    /** 被反馈的消息 ID */
    private Long messageId;

    /** 会话业务 ID（冗余，便于按会话统计） */
    private String sessionId;

    /** 反馈人 ID */
    private Long userId;

    /** 评价：1 赞 2 踩 */
    private Integer rating;

    /** 踩的原因（答非所问 / 引用错误 / 内容不全 / 其他说明）；点赞时清空为 null */
    private String reason;

    private LocalDateTime createTime;
}
