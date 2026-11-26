package com.qidianit.rag.ai.controller;

import com.qidianit.rag.ai.dto.McpRetrieveRequest;
import com.qidianit.rag.ai.entity.McpCallLog;
import com.qidianit.rag.ai.mapper.McpCallLogMapper;
import com.qidianit.rag.ai.service.RetrievalService;
import com.qidianit.rag.ai.support.AiTrace;
import com.qidianit.rag.ai.vo.McpRetrieveVO;
import com.qidianit.rag.ai.vo.RetrievalChunkVO;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.result.R;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 内部开放接口：给 {@code rag-mcp-server} 调用的检索入口
 *
 * <p><b>为什么单独一个 /internal 前缀而不复用 /ai 的业务接口</b>：
 * 这组接口的调用方不是浏览器用户，而是另一个服务（经 MCP 工具中转的 Agent），
 * 鉴权方式（内部 API Key）、记账方式（mcp_call_log）、出参形态（给模型消费的
 * 精简结构）全都不同。混在一起只会让每一层都要做"调用方是谁"的分支判断。
 *
 * <p><b>记账位置在 rag-ai 而不是 mcp-server</b>：mcp-server 无库，
 * 状态收敛到业务服务——被调方记账永远比调用方记账可靠，
 * 调用方挂了账还在，反过来账就跟着丢了。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/ai/internal")
public class InternalController {

    private static final Logger log = LoggerFactory.getLogger(InternalController.class);

    /** 内部密钥请求头 */
    private static final String INTERNAL_KEY_HEADER = "X-Internal-Key";

    /** MCP 调用日志的工具名：当前只开放检索这一个能力 */
    private static final String TOOL_NAME = "kb_retrieve";

    /** MCP Server 名称，与 mcp-server 的 spring.ai.mcp.server.name 对应 */
    private static final String SERVER_NAME = "rag-knowledge-server";

    /** topK 默认值：外部 Agent 检索一次给 5 条足够拼上下文 */
    private static final int DEFAULT_TOP_K = 5;

    /** topK 上限：Agent 一次要 100 条只会把它的上下文窗口撑爆 */
    private static final int MAX_TOP_K = 20;

    /** 记账截断长度：request_param / response_result 列是 TEXT，超长截断防 insert 带崩 */
    private static final int LOG_TRUNCATE_LENGTH = 2000;

    private final RetrievalService retrievalService;

    private final McpCallLogMapper mcpCallLogMapper;

    /**
     * 内部密钥：mcp-server 与 rag-ai 共享的一个对称口令
     *
     * <p>为什么不复用 JWT：mcp-server 不代表任何"用户"，它代表系统本身，
     * 用户态鉴权在这里语义不成立。生产环境把 key 放 Nacos/环境变量，
     * 两边配置一致即可；本地默认值仅供开发。
     */
    @Value("${rag.internal.key:}")
    private String internalKey;

    public InternalController(RetrievalService retrievalService, McpCallLogMapper mcpCallLogMapper) {
        this.retrievalService = retrievalService;
        this.mcpCallLogMapper = mcpCallLogMapper;
    }

    /**
     * 知识库检索（MCP 工具的数据源）
     *
     * <p>直接复用问答主链的四级检索流水线（拆解 → 多路召回 + RRF →
     * 三级降级 → rerank），MCP 拿到的检索质量和用户在前台拿到的一样——
     * 开放出去的是同一条流水线，不是阉割版。
     *
     * @param internalKey 内部密钥请求头
     * @param request     检索入参
     * @return 精简的块列表（给对方模型塞上下文用）
     */
    @PostMapping("/retrieve")
    public R<McpRetrieveVO> retrieve(@RequestHeader(value = INTERNAL_KEY_HEADER, required = false) String internalKey,
                                     @Valid @RequestBody McpRetrieveRequest request) {
        // 无状态服务的鉴权前置：密钥不对直接 401，一个字节都不给它检索
        if (!StringUtils.hasText(this.internalKey)) {
            throw new BizException(503, "内部接口未启用（未配置 rag.internal.key）");
        }
        if (!this.internalKey.equals(internalKey)) {
            log.warn("内部接口密钥校验失败：question={}", request.getQuestion());
            throw new BizException(401, "内部接口密钥无效");
        }

        int topK = normalizeTopK(request.getTopK());
        long start = System.currentTimeMillis();
        AiTrace.start();
        try {
            List<RetrievalChunkVO> chunks = retrievalService.listRelevantChunk(
                    request.getQuestion(), request.getQuestion(), request.getKbId());
            List<RetrievalChunkVO> trimmed = chunks.size() > topK
                    ? new ArrayList<>(chunks.subList(0, topK)) : chunks;

            McpRetrieveVO vo = new McpRetrieveVO(toItems(trimmed), trimmed.size(),
                    System.currentTimeMillis() - start);
            recordLog(TOOL_NAME, request, summarize(trimmed), (byte) 0, null,
                    System.currentTimeMillis() - start);
            return R.ok(vo);
        } catch (Exception e) {
            // 检索失败也要记账：MCP 这条链的失败率是运维关心的核心指标
            long cost = System.currentTimeMillis() - start;
            recordLog(TOOL_NAME, request, null, (byte) 1, e.getMessage(), cost);
            log.error("MCP 检索失败：question={}", request.getQuestion(), e);
            throw e;
        } finally {
            AiTrace.clear();
        }
    }

    /**
     * 块列表转 MCP 出参
     *
     * @param chunks 检索命中的块
     * @return 精简项列表
     */
    private List<McpRetrieveVO.Item> toItems(List<RetrievalChunkVO> chunks) {
        List<McpRetrieveVO.Item> items = new ArrayList<>(chunks.size());
        for (RetrievalChunkVO chunk : chunks) {
            items.add(new McpRetrieveVO.Item(chunk.getChunkId(), chunk.getDocId() == null ? null
                    : String.valueOf(chunk.getDocId()), chunk.getContent(), chunk.getScore()));
        }
        return items;
    }

    /**
     * topK 规范化：空给默认、超限给上限、非法值按默认
     *
     * @param topK 原始值
     * @return 规范后的条数
     */
    private int normalizeTopK(Integer topK) {
        if (topK == null || topK <= 0) {
            return DEFAULT_TOP_K;
        }
        return Math.min(topK, MAX_TOP_K);
    }

    /**
     * 结果摘要：给 mcp_call_log 存一个"这条调用返回了什么"的线索
     *
     * @param chunks 命中的块
     * @return 摘要文本
     */
    private String summarize(List<RetrievalChunkVO> chunks) {
        if (chunks.isEmpty()) {
            return "无命中";
        }
        StringBuilder sb = new StringBuilder("命中 ").append(chunks.size()).append(" 条：");
        for (RetrievalChunkVO chunk : chunks) {
            String preview = chunk.getContent() == null ? ""
                    : chunk.getContent().substring(0, Math.min(80, chunk.getContent().length()));
            sb.append("[docId=").append(chunk.getDocId()).append("] ").append(preview).append(" / ");
        }
        return truncate(sb.toString());
    }

    /**
     * 写 MCP 调用日志
     *
     * <p>记账失败只告警不抛出——账丢一条可以接受，把调用方搞挂不行。
     *
     * @param toolName 工具名
     * @param request  入参
     * @param result   结果摘要（失败时为 null）
     * @param status   0 成功 1 失败
     * @param errorMsg 失败原因
     * @param costTime 耗时毫秒
     */
    private void recordLog(String toolName, McpRetrieveRequest request, String result,
                           byte status, String errorMsg, long costTime) {
        try {
            McpCallLog entity = new McpCallLog();
            entity.setServerName(SERVER_NAME);
            entity.setToolName(toolName);
            entity.setCaller("external-agent");
            entity.setRequestParam(truncate("question=" + request.getQuestion()
                    + ", kbId=" + request.getKbId() + ", topK=" + request.getTopK()));
            entity.setResponseResult(result);
            entity.setCallStatus((int) status);
            entity.setErrorMsg(truncate(errorMsg));
            entity.setCostTime(costTime);
            mcpCallLogMapper.insert(entity);
        } catch (Exception e) {
            log.warn("MCP 调用日志落库失败：toolName={}", toolName, e);
        }
    }

    /**
     * 截断超长文本到日志列安全长度
     *
     * @param text 原始文本
     * @return 截断后的文本
     */
    private String truncate(String text) {
        if (text == null || text.length() <= LOG_TRUNCATE_LENGTH) {
            return text;
        }
        return text.substring(0, LOG_TRUNCATE_LENGTH);
    }
}
