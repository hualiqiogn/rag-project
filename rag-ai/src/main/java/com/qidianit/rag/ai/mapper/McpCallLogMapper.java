package com.qidianit.rag.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qidianit.rag.ai.entity.McpCallLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * MCP 调用日志 Mapper
 *
 * <p>只做 insert，没有查询——账先记下来，报表侧（统计分析）要消费时
 * 再在 StatsMapper 里按口径聚合，不在写入侧预埋查询。
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface McpCallLogMapper extends BaseMapper<McpCallLog> {
}
