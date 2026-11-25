package com.qidianit.rag.ingest.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 索引管线专用线程池
 *
 * <p>为什么必须自己建池，不能靠默认的 {@code SimpleAsyncTaskExecutor}：
 * 后者每来一个任务就新开一个线程，没有队列、没有上限。80 个人同时点"入库"
 * 就是 80 个线程同时调 DashScope 的 embedding 接口——既会被限流，
 * 又会把堆内存按文档大小成倍放大（每个任务手里都攥着一份文件和一份分块结果）。
 *
 * <p>为什么用 Spring 的 {@link ThreadPoolTaskExecutor} 而不是 {@code Executors.newFixedThreadPool}：
 * 阿里手册禁止用 Executors 建池（无界队列会 OOM），且 Spring 这个封装带优雅停机
 * （{@code setWaitForTasksToCompleteOnShutdown}），应用重启时不会把跑到一半的任务直接砍掉。
 *
 * <p><b>这里刻意没有 {@code @EnableAsync}</b>：管线是显式把任务提交给这个池
 * （{@code indexExecutor.execute(...)}），不是靠 {@code @Async} 注解驱动。
 * 开着 {@code @EnableAsync} 会让人以为"某一步是自动异步的"，而真正的线程边界
 * 藏在 submit 那一行——排查并发问题时，看不见的异步最难查。
 *
 * <p>参数与 Nacos {@code rag.ingest.core-pool-size / max-pool-size / queue-capacity} 同名，
 * 都给了默认值：本地裸起时少配一项不该导致启动失败（{@code Could not resolve placeholder}）。
 *
 * @author 戴着假发的程序员
 */
@Configuration
public class AsyncConfig {

    /** 常驻线程数。4 个足够消化单机上传节奏，再大只是在抢 embedding 接口的配额 */
    private static final int DEFAULT_CORE_POOL_SIZE = 4;

    /** 峰值线程数。队列满才会扩到它，扩到这里还满就触发拒绝策略 */
    private static final int DEFAULT_MAX_POOL_SIZE = 8;

    /** 等待队列长度。按单篇文档几十秒估算，200 个大约对应 40 分钟的积压上限 */
    private static final int DEFAULT_QUEUE_CAPACITY = 200;

    /**
     * 构建索引线程池
     *
     * <p>线程名统一前缀 {@code index-}：日志里一眼能分清"这条是 Tomcat 请求线程
     * 还是管线线程"，否则出问题只能在成百条 http-nio 里翻。
     *
     * @param core  常驻线程数
     * @param max   最大线程数
     * @param queue 队列容量
     * @return 已初始化的线程池，由 Spring 管理生命周期
     */
    @Bean("indexExecutor")
    public ThreadPoolTaskExecutor indexExecutor(
            @Value("${rag.ingest.core-pool-size:" + DEFAULT_CORE_POOL_SIZE + "}") int core,
            @Value("${rag.ingest.max-pool-size:" + DEFAULT_MAX_POOL_SIZE + "}") int max,
            @Value("${rag.ingest.queue-capacity:" + DEFAULT_QUEUE_CAPACITY + "}") int queue) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(core);
        executor.setMaxPoolSize(max);
        executor.setQueueCapacity(queue);
        executor.setThreadNamePrefix("index-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        // 应用停机时等在跑的任务收尾，别把写了一半的分块事务砍掉
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.initialize();
        return executor;
    }
}
