package com.qidianit.rag.ai.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 消息实体（对应表 chat_message）
 *
 * <p><b>retrieved_chunks 只存块 ID 数组</b>（如 {@code [101,205,309]}），不存块正文：
 * 一条回答命中 5 块、每块 500 字就是 2500 字冗余，而块 ID 只占几个字节。
 * 历史消息要展示引用原文时，拿 ID 回 PG 批量捞一次即可（见 RetrievalDao）。
 *
 * <p>字段名 {@code msgRole} 而不是 {@code role}：{@code role} 是 MySQL 8 的保留字，
 * 不加前缀就得在每条 SQL 里写反引号，漏一处就是语法错误。
 *
 * @author 戴着假发的程序员
 */
@Data
public class ChatMessage {

    private Long id;

    /** 所属会话业务 ID（UUID），与 chat_session.session_id 关联 */
    private String sessionId;

    /** 所属用户 ID，冗余列：权限校验免 join */
    private Long userId;

    /** 角色：user / assistant / system */
    private String msgRole;

    /** 消息正文；assistant 存 Markdown 原文 */
    private String content;

    /** 生成该条消息的模型，如 qwen-plus；用户消息为空 */
    private String modelCode;

    /** 输入 token 数 */
    private Integer promptTokens;

    /** 输出 token 数 */
    private Integer completionTokens;

    /** 合计 token，用于计费与统计大屏 */
    private Integer totalTokens;

    /** 命中的知识块 ID JSON 数组，如 [101,205,309]；引用溯源全靠它 */
    private String retrievedChunks;

    /** 本次生成耗时（毫秒） */
    private Long costTime;

    /** 状态：0成功 1失败 2生成中断 */
    private Integer msgStatus;

    private LocalDateTime createTime;
}
