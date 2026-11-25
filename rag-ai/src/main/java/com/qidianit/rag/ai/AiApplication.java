package com.qidianit.rag.ai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 服务启动类（阶段 4 充实：RAG / FC / 会话）
 *
 * @author 戴着假发的程序员
 */
@EnableDiscoveryClient
@SpringBootApplication(scanBasePackages = "com.qidianit.rag")
public class AiApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiApplication.class, args);
    }

    @RestController
    @RequestMapping("/ai")
    static class PingController {

        @GetMapping("/ping")
        public String ping() {
            return "rag-ai alive";
        }
    }
}
