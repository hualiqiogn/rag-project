package com.qidianit.rag.ai.service;

import com.qidianit.rag.ai.vo.ReferenceVO;
import com.qidianit.rag.ai.vo.RetrievalChunkVO;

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
     * @param question 用户问句
     * @param kbId     限定知识库；为 null 表示全部知识库
     * @return 命中的块，按相似度倒序，且已按上下文预算截断；无命中时为空列表
     */
    List<RetrievalChunkVO> listRelevantChunk(String question, Long kbId);

    /**
     * 按块 ID 回查引用卡片（历史消息用，不重算相似度）
     *
     * @param chunkIds 块 ID 列表，顺序即引用编号顺序
     * @return 引用列表；查不到的 ID 会被跳过，保证不因脏 ID 整条历史失败
     */
    List<ReferenceVO> listReference(List<Long> chunkIds);
}
