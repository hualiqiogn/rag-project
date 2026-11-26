package com.qidianit.rag.ai.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 消息管理 VO（管理端跨用户视角）
 *
 * <p>在消息实体之上补了三类管理端才关心的信息：
 * 意图与改写句（分流/改写效果复盘）、审核状态与意见（L1/L2 抽查）、
 * 反馈聚合（赞数/踩数/踩的原因）。
 *
 * <p><b>反馈不 join 明细而走聚合子查询</b>：chat_feedback 的唯一键是
 * (message_id, user_id)，同一条消息可以被多个用户分别点赞点踩，
 * 直接 join 会让一行消息膨胀成 N 行，分页 total 全乱。
 *
 * @author 戴着假发的程序员
 */
@Data
public class AdminMessageVO {

    /** 消息主键 */
    private Long id;

    /** 所属会话业务 ID（UUID） */
    private String sessionId;

    /** 所属用户 ID（冗余列） */
    private Long userId;

    /** 角色：user / assistant / system */
    private String msgRole;

    /** 消息正文；assistant 存 Markdown 原文 */
    private String content;

    /** 生成该条消息的模型编码；用户消息为空 */
    private String modelCode;

    /** 输入 token 数 */
    private Integer promptTokens;

    /** 输出 token 数 */
    private Integer completionTokens;

    /** 合计 token */
    private Integer totalTokens;

    /** 生成耗时（毫秒）；用户消息为空 */
    private Long costTime;

    /** 状态：0 成功 1 失败 2 生成中断 */
    private Integer msgStatus;

    /** 意图：kb_qa / chitchat / oos / clarify */
    private String intent;

    /** 改写后用于检索的问题；未发生改写为 null */
    private String rewrittenQuery;

    /** 审核：0 未审 1 通过 2 部分 3 未通过（已放行带标记） */
    private Integer auditStatus;

    /** 审核意见 */
    private String auditReason;

    /** 点赞数（聚合自 chat_feedback） */
    private Integer likeCount;

    /** 点踩数（聚合自 chat_feedback） */
    private Integer dislikeCount;

    /** 踩的原因合集（多人踩用分号拼接；点赞原因为空） */
    private String feedbackReasons;

    private LocalDateTime createTime;
}
