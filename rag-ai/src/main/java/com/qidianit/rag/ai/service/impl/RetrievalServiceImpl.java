package com.qidianit.rag.ai.service.impl;

import com.qidianit.rag.ai.dao.RetrievalDao;
import com.qidianit.rag.ai.dto.AiCallLogDTO;
import com.qidianit.rag.ai.entity.AiModel;
import com.qidianit.rag.ai.enums.AiCallSceneEnum;
import com.qidianit.rag.ai.enums.AiCallStatusEnum;
import com.qidianit.rag.ai.enums.SceneTypeEnum;
import com.qidianit.rag.ai.interceptor.UserContext;
import com.qidianit.rag.ai.service.AiCallLogService;
import com.qidianit.rag.ai.service.RetrievalService;
import com.qidianit.rag.ai.support.AiModelRouter;
import com.qidianit.rag.ai.support.ModelFactory;
import com.qidianit.rag.ai.vo.ReferenceVO;
import com.qidianit.rag.ai.vo.RetrievalChunkVO;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 检索服务实现
 *
 * <p>三件事按顺序做：<b>问句向量化 → pgvector 余弦检索 → 按上下文预算截断</b>。
 * 顺序不能调：先截断再检索就成了"随机取几块"；不截断则长文档会一次把
 * Prompt 撑爆，模型直接 400。
 *
 * <p><b>向量模型走场景配置，但不走降级链</b>：换一个 embedding 模型，向量空间就变了，
 * 已入库的向量全部失真，用户看到的是一本正经的错误答案——比报错更恶劣。
 * 所以这里只取场景里 sort 最小的那一个，调不通就快速失败。降级是对话模型的特权。
 *
 * <p>向量化这一步顺带记一条 {@code ai_call_log}：它是本次提问的第一笔模型消耗，
 * 不记的话总成本会漏一段。记账是旁路，失败也不影响检索。
 *
 * @author 戴着假发的程序员
 */
@Service
public class RetrievalServiceImpl implements RetrievalService {

    private static final Logger log = LoggerFactory.getLogger(RetrievalServiceImpl.class);

    /** 字符数折算 token 的经验系数；宁可略高估，不要低报 */
    private static final double CHARS_TO_TOKEN_RATIO = 0.7;

    private final RetrievalDao retrievalDao;

    private final AiModelRouter modelRouter;

    private final ModelFactory modelFactory;

    private final AiCallLogService aiCallLogService;

    /** 召回条数：太小答不全，太大噪声多、Token 贵 */
    @Value("${rag.retrieval.top-k:5}")
    private int topK;

    /**
     * 相似度下限：低于它的块不进 Prompt，宁可回答"资料里没有"
     *
     * <p>默认值 0.35 与实测标定对齐：text-embedding-v4 的余弦分数整体偏低，
     * 0.65 会把真正相关的块也滤掉，表现是"明明入库了却查不到"。
     * 改阈值优先改 Nacos 配置项 rag.retrieval.similarity-threshold，这里只是兜底。
     */
    @Value("${rag.retrieval.similarity-threshold:0.35}")
    private double similarityThreshold;

    /** 拼进 Prompt 的上下文字符预算，防超长 */
    @Value("${rag.retrieval.max-context-chars:6000}")
    private int maxContextChars;

    public RetrievalServiceImpl(RetrievalDao retrievalDao,
                                AiModelRouter modelRouter,
                                ModelFactory modelFactory,
                                AiCallLogService aiCallLogService) {
        this.retrievalDao = retrievalDao;
        this.modelRouter = modelRouter;
        this.modelFactory = modelFactory;
        this.aiCallLogService = aiCallLogService;
    }

    /**
     * 召回与问题最相关的知识块
     *
     * @param question 用户问句
     * @param kbId     限定知识库；为 null 表示全部知识库
     * @return 命中的块，按相似度倒序；无命中时为空列表
     */
    @Override
    public List<RetrievalChunkVO> listRelevantChunk(String question, Long kbId) {
        // 场景里排第一的就是建库时用的那个模型；换模型必须重建索引，这里不替用户决定
        AiModel embedModel = modelRouter.candidates(SceneTypeEnum.EMBEDDING).get(0);
        long start = System.currentTimeMillis();
        float[] vector;
        try {
            // 用与建库时同一个 embedding 模型，否则向量不在同一个语义空间，距离毫无意义
            vector = modelFactory.embeddingModel(embedModel).embed(question);
        } catch (Exception e) {
            // 向量化失败也记账：token 已经按估算扣了（接口在失败前可能已计费），
            // 更重要的是失败率本身要能查——全靠这条日志
            recordEmbeddingCall(embedModel.getModelCode(), question,
                    System.currentTimeMillis() - start, e.getMessage());
            // 鉴权失败、限流、超时、维度不符都到这。这里不吞异常：
            // 检索失败还硬编答案，比直接报错更糟——用户会以为知识点本来就不存在
            throw new BizException(500, "问句向量化失败：" + e.getMessage());
        }
        recordEmbeddingCall(embedModel.getModelCode(), question,
                System.currentTimeMillis() - start, null);
        String literal = RetrievalDao.toVectorLiteral(vector);
        List<RetrievalChunkVO> chunks = retrievalDao.listRelevantChunk(literal, kbId, topK, similarityThreshold);
        List<RetrievalChunkVO> limited = RetrievalDao.limitByChars(chunks, maxContextChars);
        log.info("检索完成：kbId={}，模型={}，命中 {} 块，截断后 {} 块，耗时 {}ms",
                kbId, embedModel.getModelCode(), chunks.size(), limited.size(),
                System.currentTimeMillis() - start);
        return limited;
    }

    /**
     * 记一条向量化调用
     *
     * <p>{@code EmbeddingModel.embed(String)} 只返回 float[]，拿不到 usage，所以 token 是估算的
     * ——但"估算"不等于"不算"：少了这条日志，一次提问的总成本会漏掉向量化那一段，
     * 问答页显示的 token 也永远跟账单对不上。
     *
     * <p>sessionId 留空：检索服务不持有会话上下文。这条日志靠 trace_id 与同一次提问的
     * 其他调用串联，为一个旁路字段去改服务接口签名不划算。
     *
     * @param modelCode 实际调用的向量模型名
     * @param question  用户提问原文（按字符数估算 token）
     * @param costTime  本次向量化耗时（毫秒）
     * @param errorMsg  失败原因；成功传 null
     */
    private void recordEmbeddingCall(String modelCode, String question, long costTime, String errorMsg) {
        int estimatedTokens = estimateTokens(question);
        AiCallLogDTO callLog = new AiCallLogDTO();
        callLog.setUserId(UserContext.getUserId());
        callLog.setScene(AiCallSceneEnum.EMBEDDING);
        callLog.setModelCode(modelCode);
        callLog.setPromptTokens(estimatedTokens);
        callLog.setCompletionTokens(0);
        callLog.setTotalTokens(estimatedTokens);
        callLog.setCostTime(costTime);
        callLog.setStatus(errorMsg == null ? AiCallStatusEnum.SUCCESS : AiCallStatusEnum.FAILED);
        callLog.setErrorMsg(errorMsg);
        aiCallLogService.record(callLog);
    }

    /**
     * 按字符数估算 token
     *
     * <p>粗糙但够用：中文约 1 字 ≈ 0.7 token，英文约 1 词 ≈ 1.3 token，
     * 混排按字符数取折中。问题只有几十个字，误差对成本判断没有影响；
     * 而且 embedding 消耗在总成本里通常不到 5%，不值得为它引一个分词器。
     *
     * @param text 待估算文本
     * @return 估算 token 数，向上取整
     */
    private int estimateTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return (int) Math.ceil(text.length() * CHARS_TO_TOKEN_RATIO);
    }

    /**
     * 按块 ID 回查引用卡片
     *
     * @param chunkIds 块 ID 列表，顺序即引用编号顺序
     * @return 引用列表；查不到的 ID 跳过
     */
    @Override
    public List<ReferenceVO> listReference(List<Long> chunkIds) {
        if (chunkIds == null || chunkIds.isEmpty()) {
            return List.of();
        }
        Map<Long, RetrievalChunkVO> chunkMap = retrievalDao.mapChunkByIds(chunkIds);
        List<ReferenceVO> references = new ArrayList<>(chunkIds.size());
        for (Long chunkId : chunkIds) {
            RetrievalChunkVO chunk = chunkMap.get(chunkId);
            if (chunk == null) {
                // 块可能因为重建索引被删了，历史消息不该因此整条打不开
                log.warn("引用块已不存在，跳过：chunkId={}", chunkId);
                continue;
            }
            references.add(toReference(chunk));
        }
        return references;
    }

    /**
     * 检索结果转引用卡片
     *
     * @param chunk 命中的块
     * @return 引用卡片
     */
    private ReferenceVO toReference(RetrievalChunkVO chunk) {
        ReferenceVO reference = new ReferenceVO();
        reference.setChunkId(chunk.getChunkId());
        reference.setDocId(chunk.getDocId());
        reference.setChunkIndex(chunk.getChunkIndex());
        reference.setContent(chunk.getContent());
        reference.setScore(chunk.getScore());
        return reference;
    }
}
