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
}
