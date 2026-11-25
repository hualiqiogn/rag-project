package com.qidianit.rag.ingest.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识库列表项 / 编辑回显
 *
 * <p>和实体的差别只有两点，但都值得单独说出来：
 * <ul>
 *   <li>不带 {@code deleted}、{@code ownerId} 这类内部字段——接口契约里没有它们的位置；</li>
 *   <li>带 {@code docCount} / {@code chunkCount}，列表页直接显示"已灌多少数据"，
 *       这是运营最关心的一个数，不该让前端再发一次统计请求。</li>
 * </ul>
 *
 * @author 戴着假发的程序员
 */
@Data
public class KbKnowledgeVO {

    private Long id;

    private String kbName;

    private String kbCode;

    private String description;

    private String embeddingModel;

    private Integer dimension;

    private Integer chunkSize;

    private Integer chunkOverlap;

    /** 文档数（冗余统计） */
    private Integer docCount;

    /** 分块数（冗余统计） */
    private Integer chunkCount;

    /** 0正常 1停用 */
    private Integer status;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
