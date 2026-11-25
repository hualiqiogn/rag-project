package com.qidianit.rag.ingest.service;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.ingest.dto.CrawlTaskRequest;
import com.qidianit.rag.ingest.entity.CrawlLog;
import com.qidianit.rag.ingest.vo.CrawlTaskVO;

/**
 * 采集任务管理
 *
 * @author 戴着假发的程序员
 */
public interface CrawlService {

    PageResult<CrawlTaskVO> page(long pageNum, long pageSize, String keyword, String sourceType);

    CrawlTaskVO create(CrawlTaskRequest req, Long userId);

    CrawlTaskVO update(Long id, CrawlTaskRequest req, Long userId);

    void delete(Long id);

    /** 立即执行：抢到锁就丢线程池，接口立刻返回 */
    void run(Long id);

    PageResult<CrawlLog> logs(Long taskId, long pageNum, long pageSize);
}
