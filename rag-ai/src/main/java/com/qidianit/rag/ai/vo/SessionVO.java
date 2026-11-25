package com.qidianit.rag.ai.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 会话（左侧会话栏的一项）
 *
 * <p>不含 {@code userId}、不含自增 {@code id}：前端只需要拿 {@code sessionId} 调接口，
 * 主键和归属用户属于服务端内部信息，下发了只会给人留下"能改 id 试试"的念头。
 *
 * @author 戴着假发的程序员
 */
@Data
public class SessionVO {

    /** 会话业务 ID（UUID） */
    private String sessionId;

    /** 会话标题 */
    private String title;

    /** 最后一条消息时间，列表按它倒序 */
    private LocalDateTime lastMessageTime;

    /** 创建时间 */
    private LocalDateTime createTime;
}
