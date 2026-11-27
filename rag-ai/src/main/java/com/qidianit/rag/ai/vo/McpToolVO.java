package com.qidianit.rag.ai.vo;

import lombok.Data;

/**
 * MCP 工具清单项（管理页展示）
 *
 * <p>工具元数据本身在 {@code rag-mcp-server} 的 {@code @Tool} 注解里，
 * 那边无库、也不对管理端暴露 HTTP 接口；这里放一份"镜像清单"用于展示，
 * 调用次数等动态字段则实时查 rag_ai 的 mcp_call_log。
 * 新增工具时需要同步在 {@code McpToolServiceImpl} 里加一条元数据。
 *
 * @author 戴着假发的程序员
 */
@Data
public class McpToolVO {

    /** 工具名，与 @Tool(name=...) 完全一致 */
    private String name;

    /** 工具描述：决定外部 Agent 会不会在正确时机调用它 */
    private String description;

    /** 暴露协议：当前为 WebMVC SSE */
    private String transport;

    /** MCP 服务对外地址（SSE 建连端点） */
    private String endpoint;

    /** 状态：1 启用 0 停用，与工具注册代码一致，不从数据库读 */
    private Integer status;

    /** 累计调用次数 */
    private Long totalCalls;

    /** 成功次数 */
    private Long successCalls;

    /** 失败次数 */
    private Long failCalls;
}
