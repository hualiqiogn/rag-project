package com.qidianit.rag.ai.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * MCP 检索结果：给外部 Agent 看的精简块列表
 *
 * <p>刻意不带 rankScore / trace / docUrl 等内部字段——MCP 工具的出参
 * 是给"另一个 Agent"消费的，字段越少，对方模型把它塞进上下文时
 * 浪费的 token 越少。
 *
 * @author 戴着假发的程序员
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class McpRetrieveVO {

    /** 命中的知识块 */
    private List<Item> chunks;

    /** 命中条数 */
    private Integer total;

    /** 检索耗时毫秒（四级流水线整体） */
    private Long elapsedMs;

    /**
     * 单个知识块
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item {

        /** 块 ID（Agent 需要引用原文时可用于回溯） */
        private Long chunkId;

        /** 来源文档名 */
        private String docName;

        /** 块正文 */
        private String content;

        /** 相似度得分（0~1，越大越相关） */
        private Double score;
    }
}
