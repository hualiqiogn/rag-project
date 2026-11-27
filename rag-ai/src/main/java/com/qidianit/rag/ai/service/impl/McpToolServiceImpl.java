package com.qidianit.rag.ai.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.ai.entity.McpCallLog;
import com.qidianit.rag.ai.mapper.McpCallLogMapper;
import com.qidianit.rag.ai.service.McpToolService;
import com.qidianit.rag.ai.vo.McpToolVO;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * MCP 工具管理实现
 *
 * <p>工具元数据用代码常量维护而不是建表：工具是否需要启用由
 * {@code McpToolConfig} 注册的 {@code @Tool} Bean 决定，数据库里放一份"开关"
 * 却控制不了真实的注册行为，只会误导使用者。这里只展示真实注册的工具，
 * 运行数据（调用次数/成败）才查库。
 *
 * @author 戴着假发的程序员
 */
@Service
public class McpToolServiceImpl implements McpToolService {

    /** 工具状态：启用 */
    private static final int STATUS_ENABLED = 1;

    /** 调用结果：0 成功，与 mcp_call_log.call_status 同口径 */
    private static final int CALL_SUCCESS = 0;

    /** 调用结果：1 失败 */
    private static final int CALL_FAIL = 1;

    private static final String KB_TOOL_NAME = "kb_retrieve";

    private static final String KB_TOOL_DESCRIPTION = "在企业内部制度知识库中检索与问题最相关的原文片段，"
            + "返回带编号的原文列表。回答制度相关问题前必须先调用本工具获取原文依据。";

    /** SSE 建连端点，与 rag-mcp-server application.yml 的注释保持一致 */
    private static final String KB_TOOL_ENDPOINT = "/sse";

    private final McpCallLogMapper mcpCallLogMapper;

    public McpToolServiceImpl(McpCallLogMapper mcpCallLogMapper) {
        this.mcpCallLogMapper = mcpCallLogMapper;
    }

    @Override
    public List<McpToolVO> listTools() {
        List<McpToolVO> tools = new ArrayList<>(1);
        tools.add(buildTool(KB_TOOL_NAME, KB_TOOL_DESCRIPTION, KB_TOOL_ENDPOINT));
        return tools;
    }

    @Override
    public IPage<McpCallLog> pageLogs(long pageNum, long pageSize, String toolName, String caller, Integer status) {
        LambdaQueryWrapper<McpCallLog> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(toolName)) {
            wrapper.eq(McpCallLog::getToolName, toolName);
        }
        if (StringUtils.hasText(caller)) {
            wrapper.like(McpCallLog::getCaller, caller);
        }
        if (status != null) {
            wrapper.eq(McpCallLog::getCallStatus, status);
        }
        wrapper.orderByDesc(McpCallLog::getCallTime);
        return mcpCallLogMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
    }

    /**
     * 组装一条工具元数据，并补齐三个调用计数
     *
     * @param name        工具名
     * @param description 工具描述
     * @param endpoint    SSE 端点
     * @return 工具展示对象
     */
    private McpToolVO buildTool(String name, String description, String endpoint) {
        McpToolVO vo = new McpToolVO();
        vo.setName(name);
        vo.setDescription(description);
        vo.setTransport("WebMVC SSE");
        vo.setEndpoint(endpoint);
        vo.setStatus(STATUS_ENABLED);
        vo.setTotalCalls(countCalls(name, null));
        vo.setSuccessCalls(countCalls(name, CALL_SUCCESS));
        vo.setFailCalls(countCalls(name, CALL_FAIL));
        return vo;
    }

    /**
     * 按工具与结果统计调用次数
     *
     * @param toolName 工具名
     * @param status   结果，null 表示不限
     * @return 次数
     */
    private long countCalls(String toolName, Integer status) {
        LambdaQueryWrapper<McpCallLog> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(McpCallLog::getToolName, toolName);
        if (status != null) {
            wrapper.eq(McpCallLog::getCallStatus, status);
        }
        return mcpCallLogMapper.selectCount(wrapper);
    }
}
