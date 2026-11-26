package com.qidianit.rag.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * MCP 调用日志（表 {@code mcp_call_log}）：外部 Agent 调一次 MCP 工具记一行。
 *
 * <p>与 {@code ai_call_log} 的分工：那张表记"模型花了多少钱"，这张表记
 * "开放能力被谁用了几次"。两张表都在 rag_ai 库——{@code rag-mcp-server}
 * 本身无库，记账由被调用的 {@code rag-ai} 在内部接口侧完成，
 * 这也是"MCP 服务无状态、状态收敛到业务服务"的直接体现。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("mcp_call_log")
public class McpCallLog {

    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** MCP Server 名称（对应 spring.ai.mcp.server.name） */
    private String serverName;

    /** 被调用的工具名，如 kb_retrieve */
    private String toolName;

    /** 调用方标识：external-agent / claude-desktop / cherry-studio 等 */
    private String caller;

    /** 入参 JSON（入库前截断，防止超长把 insert 带崩） */
    private String requestParam;

    /** 返回结果摘要（截断，完整结果太大没有留存价值） */
    private String responseResult;

    /** 结果：0 成功 1 失败 */
    private Integer callStatus;

    /** 异常信息（截断） */
    private String errorMsg;

    /** 耗时毫秒 */
    private Long costTime;

    /** 调用时间，交给列默认值 CURRENT_TIMESTAMP */
    private LocalDateTime callTime;
}
