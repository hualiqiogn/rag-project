package com.qidianit.rag.mcp.config;

import com.qidianit.rag.mcp.tool.KnowledgeSearchTool;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MCP 工具注册：把 {@code @Tool} 注解的方法批量转成 MCP 可发现的工具
 *
 * <p>{@link MethodToolCallbackProvider} 会反射扫描 toolObjects 里的所有
 * {@code @Tool} 方法，按注解里的 name / description 生成 JSON Schema，
 * MCP 客户端建立连接时通过 {@code tools/list} 拿到这份清单。
 * 新增工具只需要写一个带 {@code @Tool} 注解的方法，这里不用改。
 *
 * @author 戴着假发的程序员
 */
@Configuration
public class McpToolConfig {

    /**
     * 工具回调提供者
     *
     * @param knowledgeSearchTool 知识库检索工具
     * @return MCP 工具提供者
     */
    @Bean
    public ToolCallbackProvider knowledgeTools(KnowledgeSearchTool knowledgeSearchTool) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(knowledgeSearchTool)
                .build();
    }
}
