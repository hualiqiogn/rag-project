package com.qidianit.rag.ingest.doc;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.TextReader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;

/**
 * 纯文本读取策略
 *
 * <p>只接 {@code .txt}：白名单（{@code rag.ingest.allowed-ext}）里纯文本只有 txt，
 * 别写成"兜底策略"——兜底会让策略路由名存实亡。
 *
 * <p><b>编码</b>：TextReader 默认按 UTF-8 解码，与"上传/采集环节统一转 UTF-8"的约定一致。
 * 用户拿 GBK 老文档上传会得到乱码文本，这是内容问题不是读取问题，乱码会作为正常文本入库，
 * 所以白名单里的提示语要写清"仅支持 UTF-8 文本"。
 *
 * <p>产物粒度：整个文件一个 Document（TextReader 不感知段落结构），
 * 段落级的切分交给后面的 {@link DocumentSpliter}。
 *
 * @author 戴着假发的程序员
 */
@Component
public class TextReaderStrategy implements DocumentReaderStrategy {

    /** 扩展名带点，判断时统一走 {@link #supports(String)}，不要散落魔法字符串 */
    private static final String EXTENSION = ".txt";

    @Override
    public boolean supports(String fileName) {
        return fileName != null && fileName.toLowerCase().endsWith(EXTENSION);
    }

    @Override
    public List<Document> read(byte[] data, String fileName) throws IOException {
        Resource resource = new ByteArrayResource(data);
        return new TextReader(resource).get();
    }
}
