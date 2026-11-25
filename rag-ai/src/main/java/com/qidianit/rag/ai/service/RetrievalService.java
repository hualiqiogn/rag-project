package com.qidianit.rag.ai.service;

import com.qidianit.rag.ai.vo.ReferenceVO;
import com.qidianit.rag.ai.vo.RetrievalChunkVO;
import com.qidianit.rag.ai.vo.RetrievalResult;

import java.util.List;

/**
 * 检索服务：把"问句"变成"最相关的知识块"
 *
 * <p>这一步是 RAG 的"R"（Retrieval）。它只做检索，不碰数据库的写操作，
 * 也不碰大模型生成——边界清楚，才能单独拿它做召回率实验。
 *
 * @author 戴着假发的程序员
 */
public interface RetrievalService {

    /**
     * 召回与问题最相关的知识块
     *
     * <p>内部按四级流水线执行：复合问题拆解 → 多路召回 + RRF 融合 →
     * 三级降级（放宽阈值 → 换回原句）→ rerank 精排。
     * 检索失败时返回空列表（由调用方兜底），不抛异常。
     *
     * @param query            用于检索的问题（通常是改写后的句子）
     * @param originalQuestion 用户提问原句；三级降级的最后一级要换回它再搜一次
     * @param kbId             限定知识库；为 null 表示全部知识库
     * @return 命中的块，已按精排/粗排顺序排好并按上下文预算截断；无命中时为空列表
     */
    List<RetrievalChunkVO> listRelevantChunk(String query, String originalQuestion, Long kbId);

    /**
     * 带过程描述的检索：返回引用列表 + 拆解/降级/精排的 trace
     *
     * <p>【为什么是新增方法而不是改老方法签名】{@link #listRelevantChunk} 还有
     * 同步问答等多个调用方，改签名会连坐。default 实现委托到老方法并丢弃 trace，
     * 保证没重写的调用方行为不变。
     *
     * @param query            用于检索的问题（通常是改写后的句子）
     * @param originalQuestion 用户提问原句；三级降级的最后一级要换回它再搜一次
     * @param kbId             限定知识库；为 null 表示全部知识库
     * @return 引用列表 + 过程描述
     */
    default RetrievalResult listRelevantChunkWithTrace(String query, String originalQuestion, Long kbId) {
        return RetrievalResult.of(listRelevantChunk(query, originalQuestion, kbId), null);
    }

    /**
     * 按块 ID 回查引用卡片（历史消息用，不重算相似度）
     *
     * @param chunkIds 块 ID 列表，顺序即引用编号顺序
     * @return 引用列表；查不到的 ID 会被跳过，保证不因脏 ID 整条历史失败
     */
    List<ReferenceVO> listReference(List<Long> chunkIds);
}
