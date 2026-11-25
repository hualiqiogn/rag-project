package com.qidianit.rag.ingest.doc;

import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 向量化客户端：只把文本变成向量，<b>不碰数据库</b>
 *
 * <p><b>为什么不用 Spring AI 的 PgVectorStore 自动装配</b>：它会在库里自建一张
 * {@code vector_store} 表（id / content / metadata / embedding 四列），
 * 而业务表是 {@code kb_chunk}（带 kb_id、doc_id、chunk_index、enabled 的完整结构）。
 * 两套结构并存意味着"检索走一间屋、管理走另一间屋"，chunk_index 排序、
 * 按库过滤、下线单块这些业务语义在 vector_store 里根本没有落脚点。
 *
 * <p>所以把这一步拆成两半：<b>这里只做向量化，落库交给 DocumentIndexService</b>
 * （SQL 显式写 {@code ::vector} 强转）。好处是这层是纯函数——给文本、出向量，
 * 可以脱离数据库单测；坏处是维度校验少了一道数据库的兜底，
 * 所以这里显式比对 {@code expectDim}，让问题暴露在调用 embedding 的位置，
 * 而不是等到 insert 时报 "expected 1024 dimensions"。
 *
 * <p><b>为什么要分批</b>：DashScope 的 embedding 接口单次最多 10 条，
 * 超了直接报错（不是截断、不是排队）。批大小写死 10 是因为这是接口硬约束，
 * 不是可调优参数——调大了只会失败。
 *
 * @author 戴着假发的程序员
 */
@Component
public class DocumentEmbeddingClient {

    private static final Logger log = LoggerFactory.getLogger(DocumentEmbeddingClient.class);

    /** DashScope embedding 单次请求的条数上限，写死：调大只会 400 */
    private static final int BATCH_SIZE = 10;

    private final EmbeddingModel embeddingModel;

    public DocumentEmbeddingClient(EmbeddingModel embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    /**
     * 分批向量化
     *
     * @param chunks    待向量化的文本，顺序与最终入库的块序一致
     * @param expectDim 期望维度，取自 {@code kb_knowledge.dimension}
     * @return 与入参一一对应的向量列表；入参为空时返回空列表
     * @throws BizException 500 接口调用失败 / 模型产出维度与知识库配置不一致
     */
    public List<float[]> embedAll(List<String> chunks, int expectDim) {
        if (chunks == null || chunks.isEmpty()) {
            return List.of();
        }
        List<float[]> vectors = new ArrayList<>(chunks.size());
        long start = System.currentTimeMillis();
        for (int i = 0; i < chunks.size(); i += BATCH_SIZE) {
            List<String> batch = chunks.subList(i, Math.min(i + BATCH_SIZE, chunks.size()));
            try {
                vectors.addAll(embeddingModel.embed(batch));
            } catch (Exception e) {
                // 鉴权失败、限流、超时都到这。带上"第几批"：200 块的文档失败在第一批
                // 和失败在最后一批，排查方向完全不同（前者是配置问题，后者多半是限流）
                throw new BizException(500, "向量化失败（第 " + (i / BATCH_SIZE + 1)
                        + " 批，共 " + batch.size() + " 条）：" + e.getMessage());
            }
        }
        if (vectors.isEmpty()) {
            throw new BizException(500, "向量化结果为空：模型未返回任何向量");
        }
        // 维度校验放在最后统一做：分批时每批维度必然一致，逐批校验只是重复
        int actualDim = vectors.get(0).length;
        if (actualDim != expectDim) {
            // 不一致说明模型配置和知识库对不上，必须炸在这里，不能让脏向量进库
            throw new BizException(500, "向量维度不符：模型产出 " + actualDim
                    + " 维，知识库要求 " + expectDim + " 维。换模型请新建知识库，不要原地改");
        }
        log.info("向量化完成：{} 条，维度 {}，耗时 {}ms", vectors.size(), actualDim,
                System.currentTimeMillis() - start);
        return vectors;
    }
}
