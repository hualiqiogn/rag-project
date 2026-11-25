package com.qidianit.rag.auth;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * 认证服务启动类
 *
 * scanBasePackages 扫到 com.qidianit.rag，common 里的全局异常处理器才会生效
 *
 * @author 戴着假发的程序员
 */
@EnableDiscoveryClient
@SpringBootApplication(scanBasePackages = "com.qidianit.rag")
public class AuthApplication {

    public static void main(String[] args) {
        SpringApplication.run(AuthApplication.class, args);
    }
}
