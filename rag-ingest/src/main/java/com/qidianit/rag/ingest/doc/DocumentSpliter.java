package com.qidianit.rag.ingest.doc;

import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.ingest.entity.KbKnowledge;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 文档分块器：字符级递归切分（RecursiveCharacterTextSplitter 思路），块间带重叠
 *
 * <p><b>为什么不用 Spring AI 自带的 TokenTextSplitter</b>：{@code kb_knowledge.chunk_size}
 * 的语义是<b>字符数</b>（见建表注释），而 TokenTextSplitter 按 token 切——中文 1 字约折
 * 1~2 个 token，"600 字"会变成语义完全不同的"300~600 token"，建库页面上用户填的数字
 * 就失去意义了；而且它没有 overlap 参数。Token 是"给模型看"的单位，字符是"给人看"的单位，
 * 让用户在页面上填 token 数本身就是反直觉的。
 *
 * <p><b>为什么不做纯句子切分</b>：中文单句普遍远小于 chunkSize，纯按句切会产出大量
 * 零碎小块，检索时上下文不足。递归切分的思想是<b>优先保留自然边界、切不开再降级</b>：
 * 段落 → 换行 → 中文句读 → 英文句点 → 空格 → 硬切。每一层都先试，能保住语义边界就保住。
 *
 * <p><b>overlap 的实现</b>：合并完一个块后，取它的<b>尾部 overlap 个字符</b>作为下一块的
 * 开头。这样任何一句话被切断时，前文至少在相邻块里完整出现过一次，两条检索路径都能命中。
 * 代价是总量约膨胀 overlap/chunkSize（600/100 ≈ 17%），换召回率是划算的。
 *
 * <p><b>策略只认 kbKnowledge.chunkSize / chunkOverlap</b>：分块策略是<b>每个知识库自己的</b>
 * （建库时确定，改了要重建索引），Nacos 里的 {@code rag.ingest.chunk-size} 只是
 * "新建库不填时的默认值"，由建库逻辑取用，本类不读配置——同一次部署里不同库允许不同粒度。
 *
 * <p>解析产物的 metadata 里已带 docId / kbId / docName，分块只把文本变短、metadata 原样继承，
 * 入库时靠它把 kb_chunk 关联回 kb_document。
 *
 * @author 戴着假发的程序员
 */
@Component
public class DocumentSpliter {

    /**
     * 分隔符层级：下标越小语义边界越强，最后一个空串表示"硬切"兜底。
     * 顺序不能乱——先丢段落边界再去切句子，块内就全是断头句。
     */
    private static final String[] SEPARATORS = {"\n\n", "\n", "。", "！", "？", "；", ". ", " ", ""};

    /**
     * 按知识库的分块策略切分解析产物
     *
     * @param documentList 解析产物（每个 Document 通常是一页/一节），metadata 已由调度方补齐
     * @param kbKnowledge  目标知识库，分块大小与重叠都取自它（不读全局配置）
     * @return 切分后的块，metadata 继承自原文档；入参为空时返回空列表
     * @throws BizException 400 策略参数不合法（大小为非正、重叠 >= 大小）
     */
    public List<Document> split(List<Document> documentList, KbKnowledge kbKnowledge) {
        Integer size = kbKnowledge == null ? null : kbKnowledge.getChunkSize();
        if (size == null || size <= 0) {
            throw new BizException(400, "分块大小必须为正整数，当前值：" + size);
        }
        Integer overlap = kbKnowledge.getChunkOverlap();
        if (overlap == null || overlap < 0) {
            overlap = 0;
        }
        // overlap >= size 会让"尾部重叠"长过块本身，相邻两块内容完全重合，向量库里全是冗余
        if (overlap >= size) {
            throw new BizException(400, "块间重叠（" + overlap + "）必须小于分块大小（" + size + "）");
        }
        if (documentList == null || documentList.isEmpty()) {
            return List.of();
        }

        List<Document> chunks = new ArrayList<>();
        for (Document document : documentList) {
            String text = document.getText();
            if (text == null || text.isBlank()) {
                // 空页不产块：空块进了向量库，检索命中它只会稀释结果
                continue;
            }
            for (String piece : splitText(text, size, overlap)) {
                // metadata 原样继承：docId/kbId/docName 是入库关联键，丢了块就成了孤儿
                chunks.add(new Document(piece, document.getMetadata()));
            }
        }
        return chunks;
    }

    /**
     * 递归切分单篇文本：先在当前层级用分隔符打散，超长的碎片带着更细的分隔符继续递归，
     * 最后把碎片贪心合并成不超过 size 的块，并在相邻块之间制造 overlap
     *
     * @param text    待切文本，长度必须大于 size（否则上层直接返回）
     * @param size    块大小上限（字符）
     * @param overlap 相邻块重叠字符数
     * @return 切分结果，至少一块
     */
    private List<String> splitText(String text, int size, int overlap) {
        if (text.length() <= size) {
            return List.of(text);
        }
        // 选当前层级的分隔符：第一个在文本里真实出现的；都没有就落到空串（硬切）
        int level = 0;
        while (level < SEPARATORS.length - 1 && !text.contains(SEPARATORS[level])) {
            level++;
        }
        String separator = SEPARATORS[level];

        List<String> fragments = new ArrayList<>();
        if (separator.isEmpty()) {
            fragments.addAll(hardSplit(text, size, overlap));
        } else {
            for (String piece : text.split(Pattern.quote(separator))) {
                if (piece.isBlank()) {
                    continue;
                }
                if (piece.length() > size) {
                    // 碎片本身超长：带着更细的分隔符继续递归，而不是直接硬切
                    fragments.addAll(splitText(piece, size, overlap));
                } else if (piece.length() + separator.length() > size) {
                    // 补回分隔符就超限：交给硬切，避免产出一个超过 size 的块
                    fragments.addAll(hardSplit(piece, size, overlap));
                } else {
                    // 分隔符还给碎片，保住句子完整性
                    fragments.add(piece + separator);
                }
            }
        }
        return merge(fragments, size, overlap);
    }

    /**
     * 贪心合并碎片：能塞就塞进当前块，塞不下就收口开新块，并用上一块尾部制造 overlap
     *
     * @param fragments 切分后的碎片（顺序即为原文顺序）
     * @param size      块大小上限
     * @param overlap   重叠字符数
     * @return 合并后的块
     */
    private List<String> merge(List<String> fragments, int size, int overlap) {
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String fragment : fragments) {
            if (current.length() > 0 && current.length() + fragment.length() > size) {
                chunks.add(current.toString());
                String tail = current.substring(Math.max(0, current.length() - overlap));
                current = new StringBuilder(tail);
                // 若"尾部 + 碎片"仍超限，从尾部前端逐字丢弃：宁可少一点重叠，也不能破上限
                while (current.length() > 0 && current.length() + fragment.length() > size) {
                    current.deleteCharAt(0);
                }
            }
            current.append(fragment);
        }
        if (current.length() > 0) {
            chunks.add(current.toString());
        }
        return chunks;
    }

    /**
     * 无任何自然边界可用的最后手段：按 size - overlap 滑窗硬切
     *
     * @param text    待切文本
     * @param size    窗口大小
     * @param overlap 窗口重叠
     * @return 硬切片段
     */
    private List<String> hardSplit(String text, int size, int overlap) {
        List<String> pieces = new ArrayList<>();
        int step = size - overlap;
        for (int i = 0; i < text.length(); i += step) {
            pieces.add(text.substring(i, Math.min(i + size, text.length())));
            if (i + size >= text.length()) {
                break;
            }
        }
        return pieces;
    }
}
