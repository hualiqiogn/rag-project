package com.qidianit.rag.mcp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * MCP 服务端启动类（阶段 7 充实：MCP Server 工具暴露）
 *
 * @author 戴着假发的程序员
 */
@EnableDiscoveryClient
@SpringBootApplication(scanBasePackages = "com.qidianit.rag")
public class McpServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(McpServerApplication.class, args);
    }
}
