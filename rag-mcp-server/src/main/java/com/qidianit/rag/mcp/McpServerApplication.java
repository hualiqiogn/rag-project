package com.qidianit.rag.mcp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * MCP 服务端启动类
 *
 * <p>本服务无库、无状态，职责只有一件事：把 rag-ai 的知识库检索能力
 * 按 MCP 协议包装成工具，暴露给外部 Agent（Claude Desktop、Cherry Studio
 * 等任何 MCP 客户端）发现和调用。数据经 OpenFeign 从 rag-ai 拉取——
 * 这是全项目唯一一处服务间调用，不是技术上做不到直连库，
 * 而是检索流水线（拆解/多路召回/降级/rerank）是 rag-ai 的资产，
 * 复制一份实现必然和主链漂移。
 *
 * @author 戴着假发的程序员
 */
@EnableDiscoveryClient
@EnableFeignClients(basePackages = "com.qidianit.rag.mcp.feign")
@SpringBootApplication(scanBasePackages = "com.qidianit.rag")
public class McpServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(McpServerApplication.class, args);
    }
}
