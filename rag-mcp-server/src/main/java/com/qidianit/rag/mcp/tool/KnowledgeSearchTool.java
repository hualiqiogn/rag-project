package com.qidianit.rag.mcp.tool;

import com.qidianit.rag.common.result.R;
import com.qidianit.rag.mcp.feign.AiFeignClient;
import com.qidianit.rag.mcp.feign.AiFeignConfig;
import com.qidianit.rag.mcp.feign.dto.RetrieveRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 知识库检索工具：MCP 对外暴露的第一个（也是当前唯一的）工具
 *
 * <p>外部 Agent（Claude Desktop / Cherry Studio / 自研 Agent）在工具列表里
 * 看到的名字和描述就是 {@link Tool} 注解里的内容——描述写得好坏直接决定
 * 对方模型会不会在正确的时机调用它，这是工具设计里权重最高的一段文字。
 *
 * <p><b>降级语义</b>：工具方法不抛异常，失败返回一段"人话"文本。
 * MCP 的工具调用没有重试弹窗，抛异常在对方的会话里表现为整轮中断；
 * 返回错误说明文本，对方 Agent 还能自己决定换个问法或直接作答。
 *
 * @author 戴着假发的程序员
 */
@Component
public class KnowledgeSearchTool {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeSearchTool.class);

    /** 默认返回条数：5 条足够拼出一个有出处的回答，再多挤占对方上下文 */
    private static final int DEFAULT_TOP_K = 5;

    /** 单条片段预览长度：正文太长时截断，整次工具输出的 token 才可控 */
    private static final int CONTENT_PREVIEW_LENGTH = 500;

    private final AiFeignClient aiFeignClient;

    private final AiFeignConfig aiFeignConfig;

    public KnowledgeSearchTool(AiFeignClient aiFeignClient, AiFeignConfig aiFeignConfig) {
        this.aiFeignClient = aiFeignClient;
        this.aiFeignConfig = aiFeignConfig;
    }

    /**
     * 检索企业制度知识库
     *
     * @param question 检索问题
     * @param kbId     知识库 ID，可空
     * @return 编号排列的片段文本（失败时为错误说明文本）
     */
    @Tool(name = "kb_retrieve",
            description = "在企业内部制度知识库（考勤、报销、权限、采购、入职等制度文档）中"
                    + "检索与问题最相关的原文片段，返回带编号的原文列表。"
                    + "回答制度相关问题前必须先调用本工具获取原文依据，禁止凭记忆回答制度条文。")
    public String retrieveKnowledge(
            @ToolParam(description = "检索问题，中文自然语言，例如：年假可以跨年结转吗") String question,
            @ToolParam(required = false, description = "知识库 ID，不传则检索全部知识库") Long kbId) {

        if (question == null || question.isBlank()) {
            return "检索失败：问题不能为空";
        }
        try {
            R<RetrieveRequest.RetrieveResult> resp = aiFeignClient.retrieve(
                    aiFeignConfig.internalKey(), RetrieveRequest.of(question, kbId, DEFAULT_TOP_K));
            if (resp == null || resp.getCode() == null || resp.getCode() != 200 || resp.getData() == null) {
                log.warn("检索接口返回异常：code={}", resp == null ? null : resp.getCode());
                return "检索服务暂时不可用，请稍后重试";
            }
            return format(resp.getData());
        } catch (Exception e) {
            // 降级出口：连不上 / 超时 / 密钥错，全部收敛成一段可读文本
            log.error("MCP 检索工具调用失败：question={}", question, e);
            return "检索服务暂时不可用（" + e.getClass().getSimpleName() + "），请稍后重试";
        }
    }

    /**
     * 把检索结果格式化为给对方模型读的文本
     *
     * <p>编号 [1][2] 与 rag-web 前台的引用编号同一套规则：
     * 对方模型可以按编号引用出处，用户再拿着编号回来核对原文。
     *
     * @param result 检索结果
     * @return 格式化文本
     */
    private String format(RetrieveRequest.RetrieveResult result) {
        List<RetrieveRequest.ChunkItem> chunks = result.getChunks();
        if (chunks == null || chunks.isEmpty()) {
            return "知识库中没有找到与该问题相关的内容。建议：换一种问法再试，"
                    + "或直接告知用户暂无对应的制度条款。";
        }
        StringBuilder sb = new StringBuilder("共命中 ").append(chunks.size())
                .append(" 条相关片段（耗时 ").append(result.getElapsedMs()).append("ms）：\n");
        int index = 1;
        for (RetrieveRequest.ChunkItem chunk : chunks) {
            String content = chunk.getContent() == null ? ""
                    : chunk.getContent().substring(0,
                            Math.min(CONTENT_PREVIEW_LENGTH, chunk.getContent().length()));
            sb.append('[').append(index++).append("] docId=").append(chunk.getDocName())
                    .append(" chunkId=").append(chunk.getChunkId())
                    .append(" 相似度=").append(chunk.getScore() == null ? "-" : chunk.getScore())
                    .append('\n').append(content).append("\n\n");
        }
        return sb.toString();
    }
}
