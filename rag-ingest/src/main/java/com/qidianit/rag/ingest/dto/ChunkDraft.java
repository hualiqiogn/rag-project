package com.qidianit.rag.ingest.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 待落库的分块（管线 → 索引服务的输入）
 *
 * <p><b>为什么不让管线直接构造 {@link com.qidianit.rag.ingest.entity.KbChunk}</b>：
 * 实体是表的镜像，含 kb_id / doc_id / chunk_index / content_length / enabled
 * 这些"派生字段"。让调用方去填，等于把"序号按顺序从 0 编""长度自己算""enabled 传 1"
 * 三条规则外泄到每个调用点，漏一处就静默写错数据。调用方只提供它真正拥有的三样东西：
 * 文本、向量、元数据。
 *
 * <p>这个类就是管线与持久化之间的契约：切出来的块与算出来的向量放进来，
 * 剩下的（组装行、开事务、清旧块、写状态、更新 chunk_count）全在 Service 里。
 *
 * @author 戴着假发的程序员
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChunkDraft {

    /** 块文本，不能为空串（空块入库只会稀释检索结果） */
    private String content;

    /**
     * 向量，长度必须等于所属知识库的 kb_knowledge.dimension（本项目 1024）。
     *
     * <p>长度不对时 PG 会在 insert 时报 "expected 1024 dimensions, not xxx"——
     * 让数据库来校验是对的，比在 Java 里再算一遍维度可靠。
     */
    private float[] embedding;

    /**
     * 元数据，原样序列化为 JSONB。通常就是解析器给的 Document.metadata
     * （含 docId / kbId / docName / page_count 等），分块时被继承下来。允许为 null。
     */
    private Map<String, Object> metadata;
}
