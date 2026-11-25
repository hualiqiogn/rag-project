package com.qidianit.rag.ai.vo;

import lombok.Data;

/**
 * 检索命中的知识块（跨库查询结果，PG → 本服务）
 *
 * <p>只带"拼 Prompt 和画引用卡片"需要的字段，不查 {@code embedding}：
 * 1024 维向量展开约 10KB，一次召回 5 条就是 50KB 的无用负载。
 *
 * @author 戴着假发的程序员
 */
@Data
public class RetrievalChunkVO {

    /** kb_chunk 主键，引用溯源靠它回查原文 */
    private Long chunkId;

    /** 所属知识库 ID */
    private Long kbId;

    /** 所属文档 ID，引用卡片上要显示"文档{docId}" */
    private Long docId;

    /** 块在文档内的序号，引用卡片上要显示"第{chunkIndex}块" */
    private Integer chunkIndex;

    /** 块正文，拼进 Prompt 的上下文就是它 */
    private String content;

    /**
     * 相似度 0~1，由 {@code 1 - 余弦距离} 换算
     *
     * <p>历史消息回查时没有重算距离，这里是 {@code null}——前端据此省略分数，
     * 不能拿 0 冒充，否则会显示成"完全不相关"。
     */
    private Double score;

    /**
     * 排序分：单路时等于相似度；多路 RRF 融合后是 RRF 分（0.0x 量级）；
     * rerank 精排后是重排模型给的相关性分
     *
     * <p>排序只认这个字段，{@link #score} 只做展示——RRF 分 0.016 塞给用户看，
     * 用户会以为检索失败了。两个职责必须分两个字段，混用必然出错一个。
     */
    private Double rankScore;
}
