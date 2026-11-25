package com.qidianit.rag.ingest.config;

import io.minio.MinioClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MinIO 客户端配置
 *
 * <p>只暴露一个 {@link MinioClient} bean，不在这里建桶。
 * 启动时建桶意味着 MinIO 没起来整个 rag-ingest 就起不来——
 * 上传只是本服务的一个功能，不该让对象存储的可用性绑架整个服务。
 * 桶由部署脚本或运维预先创建（当前项目已有 rag-docs）。
 *
 * <p>所有配置项都给了默认值，与 Nacos 的 {@code rag.minio.*} 同名。
 * 默认值只是为了本地单机调试时少配一样东西，生产必须在 Nacos 里显式覆盖。
 *
 * @author 戴着假发的程序员
 */
@Configuration
public class MinioConfig {

    /** 对象存储地址，如 http://localhost:9000 */
    @Value("${rag.minio.endpoint:http://localhost:9000}")
    private String endpoint;

    /** 访问密钥；本地默认 minioadmin，生产走环境变量或配置中心 */
    @Value("${rag.minio.access-key:minioadmin}")
    private String accessKey;

    /** 密钥 */
    @Value("${rag.minio.secret-key:minioadmin}")
    private String secretKey;

    /**
     * 构建 MinioClient
     *
     * <p>MinioClient 是线程安全的，内部持有 OkHttp 连接池，
     * 全局一个实例即可，不要每次上传都 new 一个。
     *
     * @return 单例客户端
     */
    @Bean
    public MinioClient minioClient() {
        return MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .build();
    }
}
