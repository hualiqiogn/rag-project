package com.qidianit.rag.ingest.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.client.RestTemplate;

import java.net.HttpURLConnection;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 采集基础设施：线程池 + HTTP 客户端 + 定时调度开关
 *
 * <p>线程池故意开得很小（2 个）：采集是 IO + CPU 混合型，开大了会把
 * 服务本身的请求线程抢光——这正是"ingest 要独立成一个服务"的理由。
 *
 * @author 戴着假发的程序员
 */
@Configuration
@EnableScheduling
public class CrawlConfig {

    /**
     * 注意 bean 名不能叫 crawlExecutor：CrawlExecutor 这个类默认的 bean 名
     * 就是 crawlExecutor（类名首字母小写），两个撞名会让启动直接报
     * BeanDefinitionOverrideException。所以这里用 crawlPool 区分开。
     */
    @Bean("crawlPool")
    public ThreadPoolTaskExecutor crawlPool() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("crawl-");
        // 队列满就直接抛，让调用方把 run_status 放回去，而不是无限排队
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

    @Bean("crawlRestTemplate")
    public RestTemplate crawlRestTemplate() {
        // 禁止 HttpURLConnection 自动跟随 3xx：CrawlExecutor.assertPublicUrl
        // 只校验了初始 URL，跟随重定向会绕过校验去访问内网/云元数据地址（SSRF）。
        // SimpleClientHttpRequestFactory 底层就是 HttpURLConnection，没有 per-factory
        // 的开关，只能在进程级关掉；本服务只有采集用它，影响范围可控。
        HttpURLConnection.setFollowRedirects(false);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(20_000);
        factory.setOutputStreaming(false);
        RestTemplate restTemplate = new RestTemplate(factory);
        // 统一 UA：很多站点对空 UA 直接 403，礼貌爬取从 UA 开始
        restTemplate.getInterceptors().add((request, body, execution) -> {
            request.getHeaders().set(HttpHeaders.USER_AGENT, "rag-ingest-crawler/1.0 (teaching project)");
            return execution.execute(request, body);
        });
        return restTemplate;
    }
}
