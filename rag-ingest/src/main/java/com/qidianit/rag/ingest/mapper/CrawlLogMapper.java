package com.qidianit.rag.ingest.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qidianit.rag.ingest.entity.CrawlLog;

/**
 * 采集日志持久层
 *
 * <p>只增不改：insert 走 BaseMapper，分页查询用 LambdaQueryWrapper
 * 按 task_id 倒序即可，不值得为它单开一个 mapper.xml。
 *
 * @author 戴着假发的程序员
 */
public interface CrawlLogMapper extends BaseMapper<CrawlLog> {
}
