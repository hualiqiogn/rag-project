package com.qidianit.rag.mcp.feign.dto;

import lombok.Data;

import java.util.List;

/**
 * 检索请求 DTO（rag-ai {@code /ai/internal/retrieve} 的入参镜像）
 *
 * <p>刻意不依赖 rag-ai 模块的类：服务间通过 HTTP 契约耦合，
 * 不通过 classpath 耦合——rag-ai 改内部实现不用连带 mcp-server 重新编译，
 * 只有契约（字段名/类型）变了才需要两边同步。
 *
 * @author 戴着假发的程序员
 */
@Data
public class RetrieveRequest {

    /** 检索问题 */
    private String question;

    /** 限定知识库 ID；为空检索全部 */
    private Long kbId;

    /** 返回条数上限 */
    private Integer topK;

    /**
     * 快速构建请求
     *
     * @param question 检索问题
     * @param kbId     知识库 ID，可为 null
     * @param topK     条数上限，可为 null
     * @return 请求对象
     */
    public static RetrieveRequest of(String question, Long kbId, Integer topK) {
        RetrieveRequest request = new RetrieveRequest();
        request.setQuestion(question);
        request.setKbId(kbId);
        request.setTopK(topK);
        return request;
    }

    /**
     * 检索结果 DTO（rag-ai 返回体 data 字段的镜像）
     */
    @Data
    public static class RetrieveResult {

        /** 命中的块 */
        private List<ChunkItem> chunks;

        /** 命中条数 */
        private Integer total;

        /** 检索耗时毫秒 */
        private Long elapsedMs;
    }

    /**
     * 单个知识块
     */
    @Data
    public static class ChunkItem {

        /** 块 ID */
        private Long chunkId;

        /** 来源文档 ID */
        private String docName;

        /** 块正文 */
        private String content;

        /** 相似度得分 */
        private Double score;
    }
}
