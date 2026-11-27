package com.qidianit.rag.ai.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.qidianit.rag.ai.entity.McpCallLog;
import com.qidianit.rag.ai.vo.McpToolVO;

import java.util.List;

/**
 * MCP 工具管理与调用日志查询
 *
 * @author 戴着假发的程序员
 */
public interface McpToolService {

    /**
     * 工具清单（带累计调用次数）
     *
     * @return 工具列表
     */
    List<McpToolVO> listTools();

    /**
     * 分页查 MCP 调用日志
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页条数
     * @param toolName 工具名，可空
     * @param caller   调用方，可空
     * @param status   结果：0 成功 1 失败，可空
     * @return 分页结果，按调用时间倒序
     */
    IPage<McpCallLog> pageLogs(long pageNum, long pageSize, String toolName, String caller, Integer status);
}
