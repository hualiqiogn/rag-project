package com.qidianit.rag.ingest.doc;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;

/**
 * Word 文档读取策略（基于 Apache Tika）
 *
 * <p>只接 {@code .docx}：白名单里 Word 类只有 docx，老格式 .doc 是 1997-2003 的
 * 二进制格式，本项目明确不支持。别看 Tika 能解析上百种格式就把它当兜底策略
 * 注册成 {@code supports 恒 true}：那样它会把白名单挡不住的一切都吞进来，
 * 策略路由就名存实亡了。
 *
 * <p><b>Tika 的产物粒度是"整个文件一个 Document"</b>：它不感知 Word 的章节结构，
 * 标题正文一锅端。粒度修正交给下一步的统一分块——宁可块大一点被分块器修，
 * 也不要在读取层自作聪明地切。
 *
 * @author 戴着假发的程序员
 */
@Component
public class TikaReaderStrategy implements DocumentReaderStrategy {

    private static final String EXTENSION = ".docx";

    @Override
    public boolean supports(String fileName) {
        return fileName != null && fileName.toLowerCase().endsWith(EXTENSION);
    }

    @Override
    public List<Document> read(byte[] data, String fileName) throws IOException {
        Resource resource = new ByteArrayResource(data);
        return new TikaDocumentReader(resource).get();
    }
}
