package com.qidianit.rag.ai.vo;

import lombok.Data;

import java.util.List;

/**
 * 一次问答的响应
 *
 * <p>回答正文是 Markdown 原文，前端用 marked 解析 + DOMPurify 消毒后渲染，
 * 所以后端不做任何转义——转义了反而把 Markdown 语法打成纯文本。
 *
 * @author 戴着假发的程序员
 */
@Data
public class ChatAnswerVO {

    /** 回答正文（Markdown），正文里带 [1] [2] 引用编号 */
    private String answer;

    /** 引用列表，顺序与正文编号一一对应：第 1 项就是 [1] */
    private List<ReferenceVO> references;

    /** 实际使用的模型编码，如 qwen-plus；没调用模型时为 null */
    private String modelCode;

    /** 本次 token 消耗；未调用模型时三项均为 0 */
    private TokenUsageVO usage;

    /** 端到端耗时（毫秒），含向量化 + 检索 + 生成 */
    private Long costMillis;

    /**
     * 本次提问的意图：kb_qa / chitchat / oos / clarify。
     * 前端用它决定气泡样式：闲聊不显示引用区，澄清显示候选按钮。
     */
    private String intent;

    /**
     * 实际用于检索的问题。和用户原话不同，说明发生过指代改写，
     * 前端可以折叠显示"我理解的问题是：……"。
     * 未改写时为 null（不是空串，前端用 != null 判断）。
     */
    private String rewrittenQuery;

    /** 澄清反问文案，只有 intent=clarify 时有值 */
    private String clarify;

    /** 澄清候选问题（完整的问题，不是词语），只有 intent=clarify 时非空 */
    private List<String> clarifyOptions;

    /**
     * 审核状态：1 通过（前端静默不显示）/ 2 部分超出（底部小字提示）/
     * 3 未通过（显眼警告条 + auditReason）。未走审核的路径为 null
     */
    private Integer auditStatus;

    /** 审核意见：未通过的原因 / partially 的说明，前端 3 级警告条原文展示 */
    private String auditReason;

    /**
     * 本次回答消息的数据库 ID。前端拿它直接提交反馈（点赞/点踩），
     * 不用为了拿 ID 重拉一遍历史——重拉会覆盖刚渲染的内容、滚动位置也会跳
     */
    private Long messageId;
}
