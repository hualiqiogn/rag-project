package com.qidianit.rag.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qidianit.rag.ai.entity.AiQuota;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 配额 Mapper：账本累加用一条 upsert 完成
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface AiQuotaMapper extends BaseMapper<AiQuota> {

    /**
     * 记账累加（upsert）
     *
     * <p>三种情况一条 SQL 覆盖：
     * 首次记账插入默认行；当日累加；跨天重置 daily_used 再累加。
     * total_used 永远累加，不随跨天重置。
     *
     * @param userId 用户 ID
     * @param tokens 本次消耗 token 数
     */
    void charge(@Param("userId") Long userId, @Param("tokens") int tokens);
}
