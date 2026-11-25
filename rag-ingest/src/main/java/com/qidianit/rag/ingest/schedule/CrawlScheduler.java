package com.qidianit.rag.ingest.schedule;

import com.qidianit.rag.ingest.entity.CrawlTask;
import com.qidianit.rag.ingest.mapper.CrawlTaskMapper;
import com.qidianit.rag.ingest.service.CrawlService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 定时采集调度
 *
 * <p>每分钟扫一次"启用 + 空闲 + 有 cron"的任务：
 * next_run_time 为空 → 先登记下次时间，本轮不跑；
 * next_run_time 已到点 → 触发执行，并把 next_run_time 推到下一个周期。
 *
 * <p>为什么不用 Quartz：一共就几十个任务、分钟级精度，
 * Spring 自带的 CronExpression + 一个 @Scheduled 足够，多引一个调度框架是纯负担。
 *
 * @author 戴着假发的程序员
 */
@Component
public class CrawlScheduler {

    private static final Logger log = LoggerFactory.getLogger(CrawlScheduler.class);

    private final CrawlTaskMapper taskMapper;
    private final CrawlService crawlService;

    public CrawlScheduler(CrawlTaskMapper taskMapper, CrawlService crawlService) {
        this.taskMapper = taskMapper;
        this.crawlService = crawlService;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void tick() {
        LocalDateTime now = LocalDateTime.now();
        List<CrawlTask> tasks = taskMapper.selectScheduled(now);
        for (CrawlTask task : tasks) {
            try {
                CronExpression cron = CronExpression.parse(task.getCronExpr());
                LocalDateTime next = cron.next(now);
                if (next == null) {
                    continue;
                }
                if (task.getNextRunTime() == null) {
                    // 首次登记：这一轮先记下下次时间，避免服务刚起就把所有任务跑一遍
                    taskMapper.updateNextRunTime(task.getId(), next);
                    continue;
                }
                if (!task.getNextRunTime().isAfter(now)) {
                    crawlService.run(task.getId());
                    taskMapper.updateNextRunTime(task.getId(), next);
                }
            } catch (IllegalArgumentException e) {
                // cron 写错不能拖垮整轮调度，跳过这个任务继续看下一个
                log.warn("任务 {} 的 cron 表达式无效：{}", task.getId(), task.getCronExpr());
            } catch (Exception e) {
                // run 里抢锁失败会抛 409，属于正常竞争，别把调度线程打挂
                log.warn("任务 {} 定时触发失败：{}", task.getId(), e.getMessage());
            }
        }
    }
}
