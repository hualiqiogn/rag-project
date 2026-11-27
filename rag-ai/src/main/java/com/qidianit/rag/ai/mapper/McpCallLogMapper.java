package com.qidianit.rag.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qidianit.rag.ai.entity.McpCallLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * MCP 调用日志 Mapper
 *
 * <p>写入侧只 insert；查询侧由 {@code McpToolService} 复用 BaseMapper 的分页与计数，
 * 不给内部检索接口加任何查询方法，职责边界保持单向。
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface McpCallLogMapper extends BaseMapper<McpCallLog> {
}
