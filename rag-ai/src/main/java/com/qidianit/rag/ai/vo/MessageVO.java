package com.qidianit.rag.ai.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 历史消息（右侧消息区的一条气泡）
 *
 * <p>字段名 {@code role} 对应库里的 {@code msg_role}，转换在 Mapper 的 resultMap 里做：
 * 前端只认 {@code user / assistant} 这套语义，不该被"保留字加前缀"这种数据库细节污染。
 *
 * <p>{@code createTime} 用 {@link LocalDateTime}，靠 rag-common 里的 JacksonConfig
 * 统一格式化成 {@code yyyy-MM-dd HH:mm:ss}——不在这里手动转字符串，
 * 否则将来改格式要改遍所有 VO。
 *
 * @author 戴着假发的程序员
 */
@Data
public class MessageVO {

    private Long id;

    /** 角色：user / assistant */
    private String role;

    /** 正文；assistant 是 Markdown 原文，前端 sanitize 后渲染 */
    private String content;

    /** 生成该条消息的模型；用户消息为空 */
    private String modelCode;

    private Integer promptTokens;

    private Integer completionTokens;

    private Integer totalTokens;

    /** 生成耗时（毫秒） */
    private Long costTime;

    /** 状态：0成功 1失败 2生成中断 */
    private Integer msgStatus;

    /** 意图：kb_qa / chitchat / oos / clarify；前端用它决定气泡样式 */
    private String intent;

    /** 改写后用于检索的问题；未改写为 null，前端折叠显示"我理解的问题是……" */
    private String rewrittenQuery;

    /** 审核：0未审 1通过 2部分(有超出) 3未通过(已放行带标记)；不走审核的历史消息为 null */
    private Integer auditStatus;

    /** 审核意见：未通过的原因 / partially 的说明；通过时为 null */
    private String auditReason;

    /** 当前用户对这条消息的反馈：1 赞 2 踩；没反馈过为 null（历史回显"已反馈"状态用） */
    private Integer myFeedback;

    /** 当前用户反馈时填的原因（仅点踩时有值） */
    private String myFeedbackReason;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 引用列表；用户消息与失败消息为空 */
    private List<ReferenceVO> references;
}
