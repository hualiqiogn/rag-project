package com.qidianit.rag.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * MCP 检索请求：外部 Agent 通过 MCP 工具传来的检索入参
 *
 * <p>与前台 {@code ChatRequest} 的区别：没有 sessionId（Agent 不开会话）、
 * 没有 modelId（MCP 只做检索，不生成——生成是 Agent 自己的事）。
 * 接口越窄，暴露面越小。
 *
 * @author 戴着假发的程序员
 */
@Data
public class McpRetrieveRequest {

    /** 检索问题（Agent 的自然语言查询） */
    @NotBlank(message = "检索问题不能为空")
    @Size(max = 500, message = "检索问题不能超过 500 字")
    private String question;

    /** 限定知识库 ID；为空表示全部知识库 */
    private Long kbId;

    /** 返回条数上限；为空用默认值，超过上限按上限截断 */
    private Integer topK;
}
