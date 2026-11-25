package com.qidianit.rag.ingest.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.ingest.dto.CrawlTaskRequest;
import com.qidianit.rag.ingest.entity.CrawlLog;
import com.qidianit.rag.ingest.entity.CrawlTask;
import com.qidianit.rag.ingest.mapper.CrawlLogMapper;
import com.qidianit.rag.ingest.mapper.CrawlTaskMapper;
import com.qidianit.rag.ingest.mapper.KbKnowledgeMapper;
import com.qidianit.rag.ingest.service.CrawlExecutor;
import com.qidianit.rag.ingest.service.CrawlService;
import com.qidianit.rag.ingest.vo.CrawlTaskVO;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;

/**
 * 采集任务管理实现
 *
 * @author 戴着假发的程序员
 */
@Service
public class CrawlServiceImpl implements CrawlService {

    /** 来源类型白名单：写错的值不能进库，否则执行引擎分不出路 */
    private static final Set<String> SOURCE_TYPES = Set.of("mock", "api", "web");

    private final CrawlTaskMapper taskMapper;
    private final CrawlLogMapper logMapper;
    private final KbKnowledgeMapper kbMapper;
    private final CrawlExecutor crawlExecutor;
    private final ThreadPoolTaskExecutor crawlExecutorPool;

    public CrawlServiceImpl(CrawlTaskMapper taskMapper,
                            CrawlLogMapper logMapper,
                            KbKnowledgeMapper kbMapper,
                            CrawlExecutor crawlExecutor,
                            @Qualifier("crawlPool") ThreadPoolTaskExecutor crawlExecutorPool) {
        this.taskMapper = taskMapper;
        this.logMapper = logMapper;
        this.kbMapper = kbMapper;
        this.crawlExecutor = crawlExecutor;
        this.crawlExecutorPool = crawlExecutorPool;
    }

    @Override
    public PageResult<CrawlTaskVO> page(long pageNum, long pageSize, String keyword, String sourceType) {
        long num = Math.max(pageNum, 1);
        long size = Math.min(Math.max(pageSize, 1), 200);
        long total = taskMapper.selectPageCount(keyword, sourceType);
        if (total == 0) {
            return PageResult.empty(num, size);
        }
        List<CrawlTaskVO> rows = taskMapper.selectPage(keyword, sourceType, (num - 1) * size, size);
        return new PageResult<>(num, size, total, rows);
    }

    @Override
    public CrawlTaskVO create(CrawlTaskRequest req, Long userId) {
        validate(req);
        CrawlTask task = new CrawlTask();
        task.setTaskName(req.getTaskName().trim());
        task.setSourceType(req.getSourceType());
        task.setSourceUrl(blankToNull(req.getSourceUrl()));
        task.setCronExpr(blankToNull(req.getCronExpr()));
        task.setCrawlConfig(blankToNull(req.getCrawlConfig()) == null ? "{}" : req.getCrawlConfig());
        task.setKbId(req.getKbId());
        task.setStatus(req.getStatus() == null ? 0 : req.getStatus());
        task.setRunStatus(0);
        task.setTotalCount(0);
        task.setSuccessCount(0);
        task.setFailCount(0);
        task.setDeleted(0);
        task.setCreateBy(userId);
        task.setCreateTime(LocalDateTime.now());
        taskMapper.createTask(task);
        return taskMapper.selectVoById(task.getId());
    }

    @Override
    public CrawlTaskVO update(Long id, CrawlTaskRequest req, Long userId) {
        validate(req);
        CrawlTask exist = taskMapper.selectById(id);
        if (exist == null || Integer.valueOf(1).equals(exist.getDeleted())) {
            throw new BizException(404, "任务不存在或已删除");
        }
        if (Integer.valueOf(1).equals(exist.getRunStatus())) {
            throw new BizException(409, "任务正在执行中，不能修改");
        }
        req.setSourceUrl(blankToNull(req.getSourceUrl()));
        req.setCronExpr(blankToNull(req.getCronExpr()));
        if (blankToNull(req.getCrawlConfig()) == null) {
            req.setCrawlConfig("{}");
        }
        if (req.getStatus() == null) {
            req.setStatus(exist.getStatus());
        }
        req.setTaskName(req.getTaskName().trim());
        taskMapper.updateTask(id, req, userId);
        return taskMapper.selectVoById(id);
    }

    @Override
    public void delete(Long id) {
        CrawlTask exist = taskMapper.selectById(id);
        if (exist == null || Integer.valueOf(1).equals(exist.getDeleted())) {
            throw new BizException(404, "任务不存在或已删除");
        }
        if (Integer.valueOf(1).equals(exist.getRunStatus())) {
            throw new BizException(409, "任务正在执行中，不能删除");
        }
        // 逻辑删除：采集日志还要靠 task_id 追溯，物理删了就是孤儿数据
        taskMapper.update(null, Wrappers.<CrawlTask>lambdaUpdate()
                .eq(CrawlTask::getId, id)
                .set(CrawlTask::getDeleted, 1));
    }

    @Override
    public void run(Long id) {
        CrawlTask task = taskMapper.selectById(id);
        if (task == null || Integer.valueOf(1).equals(task.getDeleted())) {
            throw new BizException(404, "任务不存在或已删除");
        }
        // CAS 抢锁：抢不到说明已经在跑，别让同一个任务并发双跑
        if (taskMapper.casStartRun(id) == 0) {
            throw new BizException(409, "任务正在执行中，请稍后再试");
        }
        task.setRunStatus(1);
        try {
            crawlExecutorPool.execute(() -> crawlExecutor.execute(task));
        } catch (RejectedExecutionException e) {
            // 队列满：锁必须放回去，否则任务永远卡在"运行中"
            taskMapper.updateRunResult(id, "采集队列已满，本次执行被拒绝",
                    nvl(task.getTotalCount()), nvl(task.getSuccessCount()), nvl(task.getFailCount()));
            throw new BizException(503, "采集队列已满，请稍后再试");
        }
    }

    @Override
    public PageResult<CrawlLog> logs(Long taskId, long pageNum, long pageSize) {
        long num = Math.max(pageNum, 1);
        long size = Math.min(Math.max(pageSize, 1), 200);
        Page<CrawlLog> page = new Page<>(num, size);
        Page<CrawlLog> result = logMapper.selectPage(page, Wrappers.<CrawlLog>lambdaQuery()
                .eq(CrawlLog::getTaskId, taskId)
                .orderByDesc(CrawlLog::getId));
        return new PageResult<>(num, size, result.getTotal(), result.getRecords());
    }

    private void validate(CrawlTaskRequest req) {
        if (!SOURCE_TYPES.contains(req.getSourceType())) {
            throw new BizException(400, "来源类型只能是 mock / api / web");
        }
        // mock 不需要网络地址；api / web 没有地址就没法抓
        if (!"mock".equals(req.getSourceType())
                && (req.getSourceUrl() == null || req.getSourceUrl().isBlank())) {
            throw new BizException(400, "api / web 类型必须填写来源地址");
        }
        if (req.getKbId() == null || kbMapper.countById(req.getKbId()) == 0) {
            throw new BizException(400, "知识库不存在，请重新选择");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static int nvl(Integer v) {
        return v == null ? 0 : v;
    }
}
