package com.qidianit.rag.ingest.doc;

import org.springframework.ai.document.Document;

import java.io.IOException;
import java.util.List;

/**
 * 文档读取策略
 *
 * <p>解析管线的第一步：把一份文件的原始字节读成 Spring AI 的 {@link Document} 列表。
 * 不同格式的解析方式差异很大（PDF 有书签/按页两种切法、Markdown 按标题层级切、
 * HTML 要剥标签），策略模式让每种格式自己管自己，调度方按扩展名路由。
 *
 * <p><b>为什么入参是 byte[] 而不是 File</b>：本项目的文档存在 MinIO
 * （{@code kb_document.file_path} 存对象 key），管线拿到的是下载后的字节数组，
 * 从头到尾没有本地文件。
 *
 * <p><b>策略只负责"读"，不负责"切"</b>：返回的 Document 粒度由各 Reader 自定
 * （PDF 按页、Markdown 按标题），统一的分块（chunkSize / chunkOverlap）在管线的下一步做。
 * 策略也不负责补 docId / kbId 这类业务元数据——那是调度方（策略选择器）的职责，
 * 策略保持"只认识文件，不认识业务"。
 *
 * @author 戴着假发的程序员
 */
public interface DocumentReaderStrategy {

    /**
     * 判断本策略是否支持该文件
     *
     * @param fileName 原始文件名（含扩展名，可能含大写，实现方自行忽略大小写）
     * @return true 表示可处理
     */
    boolean supports(String fileName);

    /**
     * 读取文件字节，解析为 Document 列表
     *
     * @param data     文件完整字节（从 MinIO 下载）
     * @param fileName 原始文件名，用于日志与元数据
     * @return 解析产物，每个 Document 通常是一页或一节；解析不出内容时返回空列表
     * @throws IOException 解析器内部 IO 故障
     */
    List<Document> read(byte[] data, String fileName) throws IOException;
}
