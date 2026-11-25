package com.qidianit.rag.ingest.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 分块展示对象（分块预览用）
 *
 * <p><b>没有 embedding 字段，这不是遗漏</b>：1024 维 float 展开成文本约 10KB/块，
 * 一篇文档几十块就是几百 KB 的纯噪声。向量唯一的用途是算距离，
 * 而算距离发生在库内 SQL 里，前端拿到数字串做不了任何有意义的事。
 *
 * <p>{@code metadata} 保留原始 JSON 字符串而不是转成对象：结构随解析器而变
 * （PDF 有 page、Markdown 有 heading、采集有 source_url），
 * 后端硬解码成固定结构，换个解析器就得改 VO。
 *
 * @author 戴着假发的程序员
 */
@Data
public class ChunkVO {

    private Long id;

    private Long docId;

    /** 块在文档内的序号，从 0 开始 */
    private Integer chunkIndex;

    /** 块文本内容 */
    private String content;

    /** 字符数 */
    private Integer contentLength;

    /** 元数据 JSON 字符串，如 {"page":3,"docName":"xxx.pdf"} */
    private String metadata;

    /** 1 参与检索 / 0 不参与 */
    private Integer enabled;

    private LocalDateTime createTime;
}
