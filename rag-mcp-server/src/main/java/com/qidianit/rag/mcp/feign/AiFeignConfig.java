package com.qidianit.rag.mcp.feign;

import feign.Request;
import feign.Retryer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Feign 客户端配置：超时 + 重试
 *
 * <p>超时用 {@link Request.Options} Bean 而不是 yml——数值必须与
 * "检索流水线最长耗时"挂钩（拆解要调一次改写模型，rerank 要调一次精排接口，
 * 两级叠加后 P99 在 10s 量级），写代码的人最清楚这个依据，注释就在数值旁边。
 *
 * <p>重试策略：只重试连接类失败（Retryer 对 IOException 生效），
 * 最多 1 次退避 200ms——检索只读可重试，但把响应时间翻倍不值得，
 * 失败快速返回让 Agent 自己决定要不要换个问法。
 *
 * @author 戴着假发的程序员
 */
@Configuration
public class AiFeignConfig {

    /** 连接超时：rag-ai 在同一内网，建连超过 2 秒说明实例挂了，等更久没意义 */
    private static final int CONNECT_TIMEOUT_MILLIS = 2000;

    /** 读超时：检索流水线 P99 约 10s（改写模型 + 精排接口两级外部调用），留 15s 余量 */
    private static final int READ_TIMEOUT_MILLIS = 15000;

    /** 重试间隔起点 */
    private static final long RETRY_PERIOD_MILLIS = 200;

    /** 重试最大间隔 */
    private static final long RETRY_MAX_PERIOD_MILLIS = 1000;

    /** 最大尝试次数：1 次原始 + 1 次重试 */
    private static final int MAX_ATTEMPTS = 2;

    /** 内部密钥：与 rag-ai 的 rag.internal.key 保持一致 */
    @Value("${rag.internal.key:}")
    private String internalKey;

    /**
     * 密钥读取入口：工具层不直接读配置，统一从这里拿，
     * 避免"@Value 散落多处、忘了哪处没配"的问题
     *
     * @return 内部密钥
     */
    public String internalKey() {
        return internalKey;
    }

    /**
     * Feign 超时
     *
     * @return 超时选项
     */
    @Bean
    public Request.Options feignRequestOptions() {
        return new Request.Options(CONNECT_TIMEOUT_MILLIS, READ_TIMEOUT_MILLIS);
    }

    /**
     * Feign 重试
     *
     * @return 重试器
     */
    @Bean
    public Retryer feignRetryer() {
        return new Retryer.Default(RETRY_PERIOD_MILLIS, RETRY_MAX_PERIOD_MILLIS, MAX_ATTEMPTS);
    }
}
