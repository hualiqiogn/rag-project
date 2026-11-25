package com.qidianit.rag.ingest.doc;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.ExtractedTextFormatter;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.ParagraphPdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PDF 读取策略
 *
 * <p>两条路径自动选择：<b>有可用目录书签走段落切分（ParagraphPdfDocumentReader），
 * 否则退回按页切分（PagePdfDocumentReader）</b>。按页切是不得已——一页常常横跨两个
 * 主题，切出来的块检索时"半页是上一节、半页是下一节"，而书签切分能对齐章节边界。
 *
 * <p><b>探测条件必须同时满足两条，缺一不可</b>：
 * <ol>
 *   <li>outline 对象非 null —— 对应 PDF catalog 里有 /Outlines 键；</li>
 *   <li>outline 至少有一个子项 —— 对应 /Outlines 字典里有 /First。空壳的 /Outlines
 *       （只有 /Type 没有 /First）会让 {@code getDocumentOutline()} 返回非 null 的空对象，
 *       此时按它切分毫无意义。</li>
 * </ol>
 * 注意 PDFBox 3.x 用 {@code Loader.loadPDF(...)}，不再是老的 {@code PDDocument.load(...)}。
 *
 * <p>顺带一个白捡的收益：探测时 PDDocument 已在手上，{@code getNumberOfPages()}
 * 直接写进每个 Document 的 {@code page_count} 元数据——kb_document.page_count 就靠它填，
 * 不用二次解析。
 *
 * @author 戴着假发的程序员
 */
@Component
public class PdfReaderStrategy implements DocumentReaderStrategy {

    private static final Logger log = LoggerFactory.getLogger(PdfReaderStrategy.class);

    private static final String EXTENSION = ".pdf";

    /** 页眉跳过高度（pt），50pt ≈ 1.76cm；页脚同理，防止页码混进正文 */
    private static final int PAGE_MARGIN = 50;

    /** 元数据里页数的 key，与 kb_document.page_count 的语义对齐 */
    private static final String META_PAGE_COUNT = "page_count";

    @Override
    public boolean supports(String fileName) {
        return fileName != null && fileName.toLowerCase().endsWith(EXTENSION);
    }

    @Override
    public List<Document> read(byte[] data, String fileName) throws IOException {
        // 一次加载同时拿到"能否按书签切 + 总页数"，避免探测和取页数各读一遍文件
        Probe probe = probe(data, fileName);
        Resource resource = new ByteArrayResource(data);

        List<Document> documents;
        if (probe.usableOutline()) {
            try {
                documents = new ParagraphPdfDocumentReader(resource).get();
                if (documents.isEmpty()) {
                    // 有书签却一段都没切出来，说明书签结构异常，降级按页切
                    log.warn("PDF 书签无法切出有效段落，退回按页切分: {}", fileName);
                    documents = new PagePdfDocumentReader(resource, pageConfig()).get();
                } else {
                    log.info("PDF 含可用目录书签，使用段落切分: {} -> {} 个 Document", fileName, documents.size());
                }
            } catch (Exception e) {
                // 书签存在但目标页解析失败（如书签没有跳转目标），读取阶段同样会抛
                log.warn("PDF 段落切分失败，退回按页切分: {}", fileName, e);
                documents = new PagePdfDocumentReader(resource, pageConfig()).get();
            }
        } else {
            log.info("PDF 无可用目录书签，按页切分: {} ({} 页)", fileName, probe.pageCount());
            documents = new PagePdfDocumentReader(resource, pageConfig()).get();
        }
        return withPageCount(documents, probe.pageCount());
    }

    /**
     * 按页切分的配置，只对 PagePdfDocumentReader 生效（段落切分器会忽略）
     *
     * @return 每页一个 Document，去掉页眉页脚
     */
    private PdfDocumentReaderConfig pageConfig() {
        return PdfDocumentReaderConfig.builder()
                .withPageTopMargin(PAGE_MARGIN)
                .withPageBottomMargin(PAGE_MARGIN)
                .withPagesPerDocument(1)
                .withPageExtractedTextFormatter(new ExtractedTextFormatter.Builder()
                        .withNumberOfTopTextLinesToDelete(0)
                        .build())
                .build();
    }

    /**
     * 探测书签可用性并统计页数（一次加载，两个产出）
     *
     * <p>探测失败按"无书签 + 页数未知"处理：坏文件交给后续读取阶段抛真正的错误，
     * 这里只是路由判断，不该成为失败点。
     *
     * @param data     文件字节
     * @param fileName 文件名，仅用于日志
     * @return 探测结果，不会为 null
     */
    private Probe probe(byte[] data, String fileName) {
        try (PDDocument pdf = Loader.loadPDF(data)) {
            PDDocumentOutline outline = pdf.getDocumentCatalog().getDocumentOutline();
            // 不能只判 null，还要确认真的有书签条目，见类注释
            boolean usable = outline != null && outline.hasChildren();
            return new Probe(usable, pdf.getNumberOfPages());
        } catch (Exception e) {
            log.warn("探测 PDF 书签失败，按无书签处理: {}", fileName, e);
            return new Probe(false, 0);
        }
    }

    /**
     * 页数写进每个 Document 的 metadata
     *
     * @param documents 解析产物
     * @param pageCount 总页数，<= 0 表示没探测出来
     * @return 补了 page_count 的产物；页数未知时原样返回，不伪造数据
     */
    private List<Document> withPageCount(List<Document> documents, int pageCount) {
        if (pageCount <= 0) {
            return documents;
        }
        return documents.stream()
                .map(doc -> {
                    Map<String, Object> merged = new HashMap<>(doc.getMetadata());
                    merged.put(META_PAGE_COUNT, pageCount);
                    return doc.mutate().metadata(merged).build();
                })
                .toList();
    }

    /**
     * 探测结果
     *
     * @param usableOutline 是否可按书签段落切分
     * @param pageCount     总页数，0 表示未知
     */
    private record Probe(boolean usableOutline, int pageCount) {
    }
}
