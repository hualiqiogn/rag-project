package com.qidianit.rag.ingest;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * 知识库服务启动类（知识库 / 文档 / 索引管线）
 *
 * @author 戴着假发的程序员
 */
@EnableDiscoveryClient
@SpringBootApplication(scanBasePackages = "com.qidianit.rag")
public class IngestApplication {

    public static void main(String[] args) {
        SpringApplication.run(IngestApplication.class, args);
    }
}
