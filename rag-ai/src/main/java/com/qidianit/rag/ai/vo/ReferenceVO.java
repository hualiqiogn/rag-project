package com.qidianit.rag.ai.vo;

import lombok.Data;

/**
 * 引用卡片（一条回答命中的某个知识块）
 *
 * <p>这是"有出处的回答"的落点：前端把 {@code [1]} 这样的编号渲染成卡片，
 * 点开看 {@code content} 原文。{@code score} 只在新问答里算，历史消息回查时为 null。
 *
 * @author 戴着假发的程序员
 */
@Data
public class ReferenceVO {

    /** 知识块 ID，前端点卡片时用它回查原文 */
    private Long chunkId;

    /** 所属文档 ID */
    private Long docId;

    /** 块在文档内的序号 */
    private Integer chunkIndex;

    /** 块正文，抽屉里直接展示 */
    private String content;

    /** 相似度 0~1；历史消息为 null */
    private Double score;
}
