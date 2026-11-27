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
import com.qidianit.rag.ai.support.QueryRewriter;
import com.qidianit.rag.ai.support.RerankService;
import com.qidianit.rag.ai.support.RrfMerger;
import com.qidianit.rag.ai.vo.ReferenceVO;
import com.qidianit.rag.ai.vo.RetrievalChunkVO;
import com.qidianit.rag.ai.vo.RetrievalResult;
import com.qidianit.rag.ai.vo.RetrievalTraceVO;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 检索服务实现：复合问题拆解 → 多路召回 + RRF → 三级降级 → rerank 精排
 *
 * <p><b>每一级解决一个真实问题</b>：
 * <ol>
 *   <li>拆解 + 多路：一个向量装不下两个主题（"上传后多久能检索？失败了怎么办？"），
 *       平均向量两个主题都不像，各路分别召回才有答案；</li>
 *   <li>RRF：多路的相似度分数来自不同的向量比较，量纲不可比，只比名次不比分数；</li>
 *   <li>三级降级：阈值不是对错判断，是成本与召回的权衡——挡太紧会漏，
 *       库里有但差一点没过阈值的问题，放宽一档就该救回来；</li>
 *   <li>rerank：向量比"像不像"，rerank 比"答不答得上"，粗排保证不漏、精排保证排对。</li>
 * </ol>
 *
 * <p><b>降级 ≠ 重试</b>：重试是同样的请求再发一次（解决网络抖动），
 * 降级是改变条件再查一次（解决策略失配）。三级依次是
 * 正常阈值 → 阈值乘系数放宽 → 换回用户原句（改写可能跑偏，原句是另一个视角）。
 *
 * <p><b>向量模型走场景配置，但不走降级链</b>：换一个 embedding 模型，向量空间就变了，
 * 已入库的向量全部失真。向量化失败直接抛给上层，上层落"检索服务暂时不可用"。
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

    private final QueryRewriter queryRewriter;

    private final RrfMerger rrfMerger;

    private final RerankService rerankService;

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

    /** 多路召回时每路取几条；融合后仍按 topK 截断进 Prompt */
    @Value("${rag.retrieval.route-top-k:3}")
    private int routeTopK;

    /** 二级降级的阈值放宽系数：乘系数按比例放宽，比减固定值在低阈值区更可预期 */
    @Value("${rag.retrieval.fallback-ratio:0.7}")
    private double fallbackRatio;

    /** rerank 精排开关：false 或 rerank 场景没配模型时直接用粗排顺序 */
    @Value("${rag.retrieval.rerank.enabled:true}")
    private boolean rerankEnabled;

    /** 进入精排的候选上限：rerank 是逐条推理，20 条是成本与效果的常用折中 */
    @Value("${rag.retrieval.rerank.candidate-size:20}")
    private int rerankCandidateSize;

    public RetrievalServiceImpl(RetrievalDao retrievalDao,
                                AiModelRouter modelRouter,
                                ModelFactory modelFactory,
                                AiCallLogService aiCallLogService,
                                QueryRewriter queryRewriter,
                                RrfMerger rrfMerger,
                                RerankService rerankService) {
        this.retrievalDao = retrievalDao;
        this.modelRouter = modelRouter;
        this.modelFactory = modelFactory;
        this.aiCallLogService = aiCallLogService;
        this.queryRewriter = queryRewriter;
        this.rrfMerger = rrfMerger;
        this.rerankService = rerankService;
    }

    /**
     * 召回与问题最相关的知识块（四级流水线入口，只要结果不要过程）
     *
     * @param query            用于检索的问题（通常是改写后的句子）
     * @param originalQuestion 用户提问原句，三级降级最后一级用
     * @param kbId             限定知识库；为 null 表示全部知识库
     * @return 命中的块，已按精排/粗排顺序排好并按上下文预算截断；无命中时为空列表
     */
    @Override
    public List<RetrievalChunkVO> listRelevantChunk(String query, String originalQuestion, Long kbId) {
        return listRelevantChunkWithTrace(query, originalQuestion, kbId).getRefs();
    }

    /**
     * 带过程描述的四级流水线
     *
     * <p>trace 记录三件事：实际用了哪些检索式（多路还是单路）、降级到了第几级、
     * 有没有走精排——排查"明明入库了却查不到"时先看这三个字段。
     *
     * @param query            用于检索的问题（通常是改写后的句子）
     * @param originalQuestion 用户提问原句，三级降级最后一级用
     * @param kbId             限定知识库；为 null 表示全部知识库
     * @return 引用列表 + 过程描述
     */
    @Override
    public RetrievalResult listRelevantChunkWithTrace(String query, String originalQuestion, Long kbId) {
        // 场景里排第一的就是建库时用的那个模型；换模型必须重建索引，这里不替用户决定。
        // 场景被清空/所有向量模型停用时会拿到空列表：给出明确配置错误，
        // 而不是让 get(0) 抛 IndexOutOfBounds 被外层兜成含糊的"检索服务不可用"。
        List<AiModel> candidates = modelRouter.candidates(SceneTypeEnum.EMBEDDING);
        if (candidates.isEmpty()) {
            throw new BizException(500, "向量模型未配置：请在场景管理中为 embedding 场景绑定并启用一个模型");
        }
        AiModel embedModel = candidates.get(0);
        long start = System.currentTimeMillis();

        RetrievalTraceVO trace = new RetrievalTraceVO();
        trace.setSubQueries(new ArrayList<>());
        trace.setDegradedLevel(0);

        // 第 1 级：正常检索（复合问题先拆解多路，单一问题单路）
        List<RetrievalChunkVO> fused = searchWithStrategy(query, kbId, embedModel,
                similarityThreshold, true, trace.getSubQueries());
        if (fused.isEmpty()) {
            // 第 2 级：放宽阈值。减固定值在低阈值区会一下放出太多噪声，乘系数按比例放宽
            double relaxed = similarityThreshold * fallbackRatio;
            log.info("一级召回为空，放宽阈值重搜：{} → {}", similarityThreshold, relaxed);
            fused = searchWithStrategy(query, kbId, embedModel, relaxed, true, trace.getSubQueries());
            if (!fused.isEmpty()) {
                trace.setDegradedLevel(1);
            }
        }
        if (fused.isEmpty() && originalQuestion != null && !originalQuestion.equals(query)) {
            // 第 3 级：换回用户原句。改写可能跑偏（把"它"补错对象），原句是另一个视角的第二次机会
            log.info("二级召回为空，换回原句重搜：{}", originalQuestion);
            fused = searchWithStrategy(originalQuestion, kbId, embedModel,
                    similarityThreshold, false, trace.getSubQueries());
            if (!fused.isEmpty()) {
                trace.setDegradedLevel(2);
            }
        }
        if (fused.isEmpty()) {
            log.info("三级降级后仍无召回：query={}，kbId={}", query, kbId);
            return RetrievalResult.of(List.of(), trace);
        }

        // 精排：粗排保证"不漏"，rerank 保证"排对"。失败按粗排顺序继续——质量降级，功能不丢
        fused = applyRerank(query, fused, trace);

        List<RetrievalChunkVO> limited = RetrievalDao.limitByChars(fused, maxContextChars);
        log.info("检索完成：kbId={}，query={}，融合候选 {} 块，精排+截断后 {} 块，耗时 {}ms",
                kbId, query, fused.size(), limited.size(), System.currentTimeMillis() - start);
        return RetrievalResult.of(limited, trace);
    }

    /**
     * 按给定阈值执行一轮检索：复合问题走多路，单一问题单路
     *
     * <p>多路时<b>拆完立刻验证</b>：任一路召回为空，说明这个子问题根本不在库里，
     * 拆解就是错的，回退整句重查——这比把正则修到完美现实得多。
     *
     * @param query      用于检索的问题
     * @param kbId       限定知识库，可空
     * @param embedModel 向量模型
     * @param threshold  本轮相似度下限
     * @param allowDecompose 是否允许拆解（第三级降级换回原句时不再拆——先看原句本身能不能召回）
     * @param queriesOut 出参：本轮实际使用的检索式（trace 用，多路时是子问题列表）
     * @return 融合后的候选块，按 rankScore 倒序；无召回时为空列表
     */
    private List<RetrievalChunkVO> searchWithStrategy(String query, Long kbId, AiModel embedModel,
                                                      double threshold, boolean allowDecompose,
                                                      List<String> queriesOut) {
        List<String> queries = allowDecompose ? queryRewriter.decompose(query) : List.of(query);
        queriesOut.clear();
        queriesOut.addAll(queries);

        if (queries.size() == 1) {
            return singleRoute(queries.get(0), kbId, topK, threshold, embedModel);
        }

        List<List<RetrievalChunkVO>> routes = new ArrayList<>(queries.size());
        for (String subQuery : queries) {
            List<RetrievalChunkVO> route = singleRoute(subQuery, kbId, routeTopK, threshold, embedModel);
            if (route.isEmpty()) {
                // 拆解验证：某一路空 = 子问题不在库里 = 拆错了。回退整句，别把半份答案喂给融合
                log.info("拆解验证失败（子问题「{}」无召回），回退整句重查", subQuery);
                queriesOut.clear();
                queriesOut.add(query);
                return singleRoute(query, kbId, topK, threshold, embedModel);
            }
            routes.add(route);
        }

        List<RetrievalChunkVO> fused = rrfMerger.merge(routes);
        // 召回变多但进 Prompt 的条数不变：多花的是 embedding 的钱，token 成本几乎不变
        return fused.size() > topK ? new ArrayList<>(fused.subList(0, topK)) : fused;
    }

    /**
     * 单路召回：向量化 + pgvector 检索
     *
     * @param query      检索式
     * @param kbId       限定知识库，可空
     * @param routeLimit 本路召回条数
     * @param threshold  相似度下限
     * @param embedModel 向量模型
     * @return 命中的块，按相似度倒序
     */
    private List<RetrievalChunkVO> singleRoute(String query, Long kbId, int routeLimit,
                                               double threshold, AiModel embedModel) {
        long start = System.currentTimeMillis();
        float[] vector;
        try {
            // 用与建库时同一个 embedding 模型，否则向量不在同一个语义空间，距离毫无意义
            vector = modelFactory.embeddingModel(embedModel).embed(query);
        } catch (Exception e) {
            // 向量化失败也记账：token 已经按估算扣了（接口在失败前可能已计费），
            // 更重要的是失败率本身要能查——全靠这条日志
            recordEmbeddingCall(embedModel.getModelCode(), query,
                    System.currentTimeMillis() - start, e.getMessage());
            // 检索失败还硬编答案，比直接报错更糟——用户会以为知识点本来就不存在。
            // 抛给上层，由问答层落"检索服务暂时不可用"的兜底消息
            throw new BizException(500, "问句向量化失败：" + e.getMessage());
        }
        recordEmbeddingCall(embedModel.getModelCode(), query,
                System.currentTimeMillis() - start, null);

        String literal = RetrievalDao.toVectorLiteral(vector);
        List<RetrievalChunkVO> chunks = retrievalDao.listRelevantChunk(literal, kbId, routeLimit, threshold);
        for (RetrievalChunkVO chunk : chunks) {
            chunk.setRankScore(chunk.getScore());
        }
        return chunks;
    }

    /**
     * 对融合候选做 rerank 精排
     *
     * <p>只取前 {@code rerankCandidateSize} 条进精排：rerank 是逐条推理，
     * 20 条是成本与效果的常用折中。失败按粗排顺序继续——
     * rerank 失败只是排序质量回到粗排水平，不该让整次提问失败。
     *
     * @param query      精排用的问题（与召回同一句）
     * @param candidates 粗排候选
     * @param trace      过程描述：精排成功时回写 reranked=true
     * @return 精排后的前 topK 条；失败或候选过少时返回原列表
     */
    private List<RetrievalChunkVO> applyRerank(String query, List<RetrievalChunkVO> candidates,
                                               RetrievalTraceVO trace) {
        if (!rerankEnabled || candidates.size() < 2) {
            return candidates;
        }
        List<RetrievalChunkVO> pool = candidates.size() > rerankCandidateSize
                ? candidates.subList(0, rerankCandidateSize) : candidates;
        try {
            List<RetrievalChunkVO> ranked = rerankService.rerank(query, pool, topK);
            trace.setReranked(true);
            return ranked;
        } catch (Exception e) {
            log.warn("rerank 失败，按粗排顺序继续：{}", e.getMessage());
            return candidates;
        }
    }

    /**
     * 记一条向量化调用
     *
     * <p>{@code EmbeddingModel.embed(String)} 只返回 float[]，拿不到 usage，所以 token 是估算的
     * ——但"估算"不等于"不算"：少了这条日志，一次提问的总成本会漏掉向量化那一段，
     * 问答页显示的 token 也永远跟账单对不上。
     *
     * <p>多路召回时每个子问题各记一条：成本翻倍是拆解的真实代价，账上必须可见。
     *
     * @param modelCode 实际调用的向量模型名
     * @param question  本次向量化的检索式（按字符数估算 token）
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
        reference.setRankScore(chunk.getRankScore());
        return reference;
    }
}
