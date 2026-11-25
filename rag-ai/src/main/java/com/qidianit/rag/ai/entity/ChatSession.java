package com.qidianit.rag.ai.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 会话实体（对应表 chat_session）
 *
 * <p><b>两个 ID 各有分工</b>：{@code id} 是自增主键，只给数据库和后台统计用；
 * {@code sessionId} 是 UUID，是唯一下发给前端的那个。用不可猜的 UUID 直接堵掉
 * "改个数字就能看别人会话"的越权访问——这是答辩最容易被问倒的安全点。
 *
 * @author 戴着假发的程序员
 */
@Data
public class ChatSession {

    /** 自增主键，不出接口 */
    private Long id;

    /** 会话业务 ID（UUID），前端所有接口都传它 */
    private String sessionId;

    /** 所属用户 ID，每次查询都要带上，防止越权 */
    private Long userId;

    /** 会话标题，取首条提问前 20 字 */
    private String title;

    /** 使用的模型 ID（逻辑关联 ai_model.id），当前未接入模型管理，留空 */
    private Long modelId;

    /** 消息条数，冗余列：列表页免一次 count */
    private Integer messageCount;

    /** 最后一条消息时间，会话列表按它倒序 */
    private LocalDateTime lastMessageTime;

    /** 逻辑删除：0未删 1已删 */
    private Integer deleted;

    private Long createBy;

    private LocalDateTime createTime;

    private Long updateBy;

    private LocalDateTime updateTime;
}
