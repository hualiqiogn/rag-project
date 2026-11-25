package com.qidianit.rag.ingest.doc;

import org.springframework.ai.document.Document;
import org.springframework.ai.document.DocumentReader;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.markdown.config.MarkdownDocumentReaderConfig;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;

/**
 * Markdown 读取策略
 *
 * <p>按标题层级（# / ## / ###）切 Document——Markdown 天生自带结构，
 * 是所有格式里"读出来的粒度"最贴近最终分块粒度的，常见效果是一级标题一个大块、
 * 二级标题独立成块。
 *
 * <p><b>代码块和引用块都保留（includeCodeBlock / includeBlockquote = true）</b>：
 * 技术文档里恰恰是代码块和引用里藏着最核心的信息（示例代码、注意事项），
 * 默认配置会把它们丢掉。RAG 被问"怎么调这个接口"时，答案通常就在代码块里。
 *
 * @author 戴着假发的程序员
 */
@Component
public class MarkdownReaderStrategy implements DocumentReaderStrategy {

    private static final String EXTENSION = ".md";

    @Override
    public boolean supports(String fileName) {
        return fileName != null && fileName.toLowerCase().endsWith(EXTENSION);
    }

    @Override
    public List<Document> read(byte[] data, String fileName) throws IOException {
        Resource resource = new ByteArrayResource(data);
        MarkdownDocumentReaderConfig config = MarkdownDocumentReaderConfig.builder()
                // 代码块是技术文档的核心内容，不能丢
                .withIncludeCodeBlock(true)
                // 引用块多为提示/警告，同理
                .withIncludeBlockquote(true)
                .withAdditionalMetadata("file_name", fileName)
                .build();
        DocumentReader reader = new MarkdownDocumentReader(resource, config);
        return reader.get();
    }
}
