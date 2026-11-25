package com.qidianit.rag.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qidianit.rag.ai.entity.AiCallLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * AI 调用明细 Mapper
 *
 * <p>单条写入 {@code insert()}、按主键查 {@code selectById()} 这类
 * 单表操作由 {@link BaseMapper} 提供，不用写 SQL。
 *
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface AiCallLogMapper extends BaseMapper<AiCallLog> {
}