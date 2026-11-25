package com.qidianit.rag.ai.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qidianit.rag.ai.dto.AiCallLogDTO;
import com.qidianit.rag.ai.entity.AiModel;
import com.qidianit.rag.ai.enums.AiCallSceneEnum;
import com.qidianit.rag.ai.enums.AiCallStatusEnum;
import com.qidianit.rag.ai.enums.SceneTypeEnum;
import com.qidianit.rag.ai.interceptor.UserContext;
import com.qidianit.rag.ai.service.AiCallLogService;
import com.qidianit.rag.ai.vo.RetrievalChunkVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;

/**
 * 检索结果重排（rerank 精排）。
 *
 * <p><b>为什么需要两段式排序</b>：向量是"双塔"结构——问题和文档分别编码，
 * 编码时互相看不见，比的是"像不像"；rerank 是"交叉"结构——问题和每个候选拼在一起
 * 逐条打分，捕捉的是"答不答得上"。语义极近但答不上问题的定义段，
 * 会排到稍远但带代码示例的段落后面，这就是精排的价值。
 *
 * <p><b>只做精排不做粗排</b>：rerank 要把「问题 + 每个候选」拼成一条输入逐条推理，
 * 对整个库跑不可接受。标准做法是向量粗排缩到 20 条以内，这里只负责给候选重新打分。
 *
 * <p><b>失败策略与 embedding 一致——不降级</b>：但失败点不同，
 * embedding 失败会让向量空间失真，rerank 失败只是排序质量回到粗排水平，
 * 所以本类抛异常、由检索层 catch 后按粗排顺序继续——功能不丢，只降质量。
 *
 * @author 戴着假发的程序员
 */
@Component
public class RerankService {

    private static final Logger log = LoggerFactory.getLogger(RerankService.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** DashScope rerank 接口路径（baseUrl 由工厂拼好，这里只拼路径） */
    private static final String RERANK_PATH = "/api/v1/services/rerank/text-rerank/text-rerank";

    /** 单个文档超过 4000 token 会 400，按字符数 2000 截断留足余量 */
    private static final int MAX_DOC_CHARS = 2000;

    private final AiModelRouter modelRouter;

    private final ModelFactory modelFactory;

    private final AiCallLogService callLogService;

    public RerankService(AiModelRouter modelRouter,
                         ModelFactory modelFactory,
                         AiCallLogService callLogService) {
        this.modelRouter = modelRouter;
        this.modelFactory = modelFactory;
        this.callLogService = callLogService;
    }

    /**
     * 对候选块按"与问题的相关性"重新打分排序
     *
     * <p>排序分写进 {@code rankScore}（覆盖 RRF 分），{@code score} 保持原始相似度不动——
     * 前端展示"相似度 0.68"是用户能理解的量纲，rerank 分只做排序。
     *
     * @param query      用户问题（用改写后的句子，与召回时保持一致）
     * @param candidates 粗排候选（向量/RRF 排序后）
     * @param topK       返回条数
     * @return 精排后的前 topK 条；候选不足 topK 时返回全部
     * @throws Exception 接口不通、Key 无效、响应格式异常——由调用方决定怎么降级
     */
    public List<RetrievalChunkVO> rerank(String query, List<RetrievalChunkVO> candidates, int topK)
            throws Exception {
        if (candidates == null || candidates.size() < 2) {
            return candidates == null ? List.of() : candidates;
        }
        // rerank 场景只取第一个：精排失败由检索层降级，不需要在候选里挑来挑去
        AiModel model = modelRouter.candidates(SceneTypeEnum.RERANK).get(0);
        RestClient client = modelFactory.rerankRestClient(model);

        List<String> documents = new ArrayList<>(candidates.size());
        for (RetrievalChunkVO candidate : candidates) {
            documents.add(truncate(candidate.getContent()));
        }

        String request = MAPPER.writeValueAsString(java.util.Map.of(
                "model", model.getModelCode(),
                "input", java.util.Map.of("query", query, "documents", documents),
                "parameters", java.util.Map.of("top_n", candidates.size(), "return_documents", false)));

        long start = System.currentTimeMillis();
        String response;
        try {
            response = client.post().uri(RERANK_PATH).body(request).retrieve().body(String.class);
        } catch (Exception e) {
            recordCall(model, start, e.getMessage());
            throw e;
        }
        recordCall(model, start, null);

        // relevance_score：DashScope 返回的候选相关性分
        JsonNode results = MAPPER.readTree(response).path("output").path("results");
        if (!results.isArray() || results.isEmpty()) {
            throw new IllegalStateException("rerank 返回结果为空");
        }

        List<RetrievalChunkVO> ranked = new ArrayList<>(results.size());
        for (JsonNode item : results) {
            int index = item.path("index").asInt(-1);
            if (index < 0 || index >= candidates.size()) {
                continue;
            }
            RetrievalChunkVO chunk = candidates.get(index);
            chunk.setRankScore(item.path("relevance_score").asDouble(0));
            ranked.add(chunk);
        }
        ranked.sort((a, b) -> Double.compare(b.getRankScore(), a.getRankScore()));
        List<RetrievalChunkVO> top = ranked.size() > topK
                ? new ArrayList<>(ranked.subList(0, topK)) : ranked;
        log.info("rerank 精排完成：候选 {} 条，取前 {}，最高分 {}",
                candidates.size(), top.size(),
                top.isEmpty() ? "-" : top.get(0).getRankScore());
        return top;
    }

    /**
     * 记一条 rerank 调用（rerank 接口不返回 token，token 记 0）
     *
     * @param model   模型配置
     * @param start   开始时间戳
     * @param errorMsg 失败原因；成功传 null
     */
    private void recordCall(AiModel model, long start, String errorMsg) {
        AiCallLogDTO callLog = new AiCallLogDTO();
        callLog.setUserId(UserContext.getUserId());
        callLog.setScene(AiCallSceneEnum.RERANK);
        callLog.setModelCode(model.getModelCode());
        callLog.setPromptTokens(0);
        callLog.setCompletionTokens(0);
        callLog.setTotalTokens(0);
        callLog.setCostTime(System.currentTimeMillis() - start);
        callLog.setStatus(errorMsg == null ? AiCallStatusEnum.SUCCESS : AiCallStatusEnum.FAILED);
        callLog.setErrorMsg(errorMsg);
        callLogService.record(callLog);
    }

    /**
     * 文档截断：超长直接 400，这里按字符数截，比 token 精算便宜且够安全
     *
     * @param text 原文
     * @return 截断后的文本
     */
    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= MAX_DOC_CHARS ? text : text.substring(0, MAX_DOC_CHARS);
    }
}
