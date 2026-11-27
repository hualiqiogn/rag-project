package com.qidianit.rag.ai.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.qidianit.rag.ai.entity.McpCallLog;
import com.qidianit.rag.ai.interceptor.UserContext;
import com.qidianit.rag.ai.service.McpToolService;
import com.qidianit.rag.ai.vo.McpToolVO;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.result.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * MCP 工具管理接口（只读）
 *
 * <p>工具清单与调用日志都放在 rag-ai 而不是 rag-mcp-server：后者无库，
 * 而 mcp_call_log 本来就是 rag_ai 里的表。管理端从 ai 侧一个入口拿全，
 * 不用前端同时接两个服务。
 *
 * <p>只提供读接口——工具是否注册由代码决定，日志是审计数据，都不允许在页面上改。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/ai/mcp")
public class McpController {

    /** 页码上限：与其余管理接口保持一致 */
    private static final long MAX_PAGE_NUM = 10000L;

    /** 每页条数上限：与分页插件 maxLimit=200 双保险 */
    private static final long MAX_PAGE_SIZE = 100L;

    private final McpToolService mcpToolService;

    public McpController(McpToolService mcpToolService) {
        this.mcpToolService = mcpToolService;
    }

    /**
     * 工具清单（带累计调用次数）
     *
     * @return 工具列表
     */
    @GetMapping("/tools")
    public R<List<McpToolVO>> tools() {
        requireAdmin();
        return R.ok(mcpToolService.listTools());
    }

    /**
     * 分页查 MCP 调用日志
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页条数
     * @param toolName 工具名过滤，可空
     * @param caller   调用方过滤，可空
     * @param status   结果：0 成功 1 失败，可空
     * @return 分页结果
     */
    @GetMapping("/logs")
    public R<IPage<McpCallLog>> logs(@RequestParam(defaultValue = "1") long pageNum,
                                     @RequestParam(defaultValue = "10") long pageSize,
                                     @RequestParam(required = false) String toolName,
                                     @RequestParam(required = false) String caller,
                                     @RequestParam(required = false) Integer status) {
        requireAdmin();
        return R.ok(mcpToolService.pageLogs(
                clamp(pageNum, MAX_PAGE_NUM), clamp(pageSize, MAX_PAGE_SIZE), toolName, caller, status));
    }

    /**
     * 管理端鉴权：403 是"身份有效但角色不够"，不能返回 401 触发前端清 Token
     */
    private void requireAdmin() {
        if (!UserContext.isAdmin()) {
            throw new BizException(403, "无权限访问 MCP 管理数据");
        }
    }

    /**
     * 收敛分页参数
     *
     * @param value 原始值
     * @param max   上限
     * @return 收敛后的值
     */
    private long clamp(long value, long max) {
        if (value < 1) {
            return 1;
        }
        return Math.min(value, max);
    }
}
