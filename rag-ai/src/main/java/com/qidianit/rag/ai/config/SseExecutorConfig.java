package com.qidianit.rag.ai.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * SSE 流式问答专用线程池
 *
 * <p><b>为什么流式需要独立线程池</b>：SseEmitter 必须先把对象返回给 MVC 框架
 * （响应头 text/event-stream 才写得出去），生成过程再在别的线程里往 emitter 推事件。
 * 也就是说每个进行中的流式问答都要占用一个工作线程直到流结束（几秒到两分钟），
 * 和普通请求共用 Tomcat 工作线程会把连接池占穿——并发一上来所有接口一起卡死。
 *
 * <p><b>为什么不用 Executors 创建</b>：无界队列会吞掉拒绝信号，
 * 大模型超时一堆积就是 OOM。《阿里巴巴 Java 开发手册》强制要求手动创建，
 * 队列满走 AbortPolicy 快速失败，让前端立刻看到"繁忙"而不是永远转圈。
 *
 * @author 戴着假发的程序员
 */
@Configuration
public class SseExecutorConfig {

    /**
     * 流式问答执行器
     *
     * <p>核心 4、最大 16、队列 64：单机 demo 的合理量级。
     * 被拒绝时抛 RejectedExecutionException，控制器转成 503 语义的错误提示。
     *
     * @return 线程池
     */
    @Bean("sseExecutor")
    public ThreadPoolTaskExecutor sseExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(16);
        executor.setQueueCapacity(64);
        executor.setThreadNamePrefix("sse-chat-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.initialize();
        return executor;
    }
}
