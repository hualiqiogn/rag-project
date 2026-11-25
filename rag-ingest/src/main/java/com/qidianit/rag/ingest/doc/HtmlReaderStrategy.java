package com.qidianit.rag.ingest.doc;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.jsoup.JsoupDocumentReader;
import org.springframework.ai.reader.jsoup.config.JsoupDocumentReaderConfig;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;

/**
 * HTML 读取策略（基于 Jsoup）
 *
 * <p>接 {@code .html} 与 {@code .htm}：采集入库（sourceType=2）抓回来的网页、
 * 以及用户手工上传的网页文件都走这里。Jupyter 导出的 html、语雀导出的 html
 * 都能剥成正文，比 Tika 抽得更干净（Tika 会把导航栏、页脚一起吞进来）。
 *
 * <p><b>编码写死 UTF-8</b>：与 TextReaderStrategy 同一约定——上传/采集环节已统一转 UTF-8。
 * 让 Jsoup 按 meta 自己猜编码，遇到声明错误的页面会整篇乱码，反而更难排查。
 *
 * <p>{@code metadataTags} 取 author / date：给"这篇谁写的、什么时候写的"留溯源线索，
 * 抓不到也不影响主流程（解析器只是不写这两个 key）。
 *
 * @author 戴着假发的程序员
 */
@Component
public class HtmlReaderStrategy implements DocumentReaderStrategy {

    private static final String EXTENSION_HTML = ".html";

    private static final String EXTENSION_HTM = ".htm";

    /** 统一编码，理由见类注释 */
    private static final String CHARSET = "UTF-8";

    @Override
    public boolean supports(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.toLowerCase();
        return lower.endsWith(EXTENSION_HTML) || lower.endsWith(EXTENSION_HTM);
    }

    @Override
    public List<Document> read(byte[] data, String fileName) throws IOException {
        Resource resource = new ByteArrayResource(data);
        JsoupDocumentReaderConfig config = JsoupDocumentReaderConfig.builder()
                .charset(CHARSET)
                // 链接留痕：引用溯源时要知道正文里引了哪些地址
                .includeLinkUrls(true)
                .metadataTags(List.of("author", "date"))
                .additionalMetadata("file_name", fileName)
                .build();
        return new JsoupDocumentReader(resource, config).get();
    }
}
