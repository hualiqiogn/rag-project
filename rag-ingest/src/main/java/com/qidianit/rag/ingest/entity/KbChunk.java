package com.qidianit.rag.ingest.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识分块实体（对应表 kb_chunk，含 pgvector 向量列）
 *
 * <p>字段与表一一对应，只有一处"类型妥协"：{@code embedding} 在库里是
 * {@code VECTOR(1024)}，这里用 {@link String} 存 pgvector 的文本字面量
 * （{@code "[0.1,0.2,...]"}），插入时由 SQL 里的 {@code ::vector} 强转。
 * 用 float[] 需要自定义 TypeHandler，而向量只在"写"和"库内算距离"两个场景使用，
 * 读侧（分块预览）压根不需要向量——加 TypeHandler 的收益抵不上它的复杂度。
 *
 * <p>{@code metadata} 同理：库里是 JSONB，这里用 JSON 字符串。它的结构随解析器而变
 * （PDF 有 page、Markdown 有 heading、采集有 source_url），后端硬解码成固定结构，
 * 换个解析器就得改实体。
 *
 * <p><b>tokens 目前不填</b>：没有接入与模型一致的 tokenizer，填估算值会让
 * "上下文长度控制"失真。等接入模型口径再补，宁缺毋滥。
 *
 * @author 戴着假发的程序员
 */
@Data
public class KbChunk {

    private Long id;

    /** 所属知识库 ID，冗余列：检索时按库过滤，免去每次 join kb_document */
    private Long kbId;

    /** 所属文档 ID */
    private Long docId;

    /** 块在文档内的序号，从 0 开始；拼接上下文时按它排序 */
    private Integer chunkIndex;

    /** 块文本内容 */
    private String content;

    /** 内容字符数，冗余列：检索结果展示与统计用，免得到处 length() */
    private Integer contentLength;

    /** token 数，见类注释：目前不填 */
    private Integer tokens;

    /** 向量字面量 "[0.1,0.2,...]"，维度必须等于所属知识库的 dimension（本项目 1024） */
    private String embedding;

    /** 元数据 JSON 字符串，如 {"page":3,"section":"第二章"}，检索时可作过滤条件 */
    private String metadata;

    /** 是否参与检索：0否 1是。下线单篇文档不用物理删块 */
    private Integer enabled;

    private LocalDateTime createTime;
}
