package com.qidianit.rag.ingest.doc;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * 文本清洗器：把解析产物（一页/一节）规整成"可以进分块器的文本"
 *
 * <p><b>它在管线里的位置</b>：解析之后、分块之前，对应
 * {@code kb_document.status = 2}「清洗/分块中」的前半段。顺序不能反——
 * 先切块再清洗的话，{@code chunk_index} 与块内容会在清洗后失配：
 * 统计出 20 块、实际入库 17 条，编号还带空洞。
 *
 * <p><b>为什么要清洗</b>：解析器只负责"把字符抽出来"，不管排版噪声。PDF 尤其脏：
 * 页眉页脚重复、每个物理行都带硬换行、跨行英文单词被连字符切断、偶尔混进控制字符。
 * 这些噪声有两个实际危害：
 * <ol>
 *   <li>干扰分块：分块器把 {@code \n} 当语义边界，满屏硬换行会把一段话切成一堆碎片；</li>
 *   <li>污染向量：噪声字符没有语义，却占掉 chunkSize 的额度，把真正的内容挤到下一块。</li>
 * </ol>
 *
 * <p><b>为什么"规整"和"长度判断"拆成两个方法</b>：揉在一起时，长度不足就返回空串，
 * 调用方无法区分"这段本来就是空的（空白页）"和"这段被判成噪声（页眉只有 3 个字）"，
 * 日志里只能写一句含糊的"清洗后为空"。拆开后由调用方决定丢弃策略并分别计数——
 * 它才知道自己在处理"PDF 的一页"还是"HTML 的一个段落"，同一个阈值对两者含义不同。
 *
 * <p><b>不做的事</b>：不合并中文硬换行。那看着能让段落连贯，但会把 Markdown 列表、
 * 表格、代码块的结构压平。清洗只去掉"明显没用的字符"，任何猜测排版意图的改动
 * 都该留给分块器。
 *
 * @author 戴着假发的程序员
 */
@Component
public class TextCleaner {

    /**
     * 跨行连字符：PDF 排版时 {@code example} 被切成 {@code exam-} + 换行 + {@code ple}。
     * 两侧都要求是字母，避免误伤"5-\n10"这类数字区间和行尾破折号。
     */
    private static final Pattern HYPHEN_LINE_BREAK = Pattern.compile("(?<=[A-Za-z])-\\n(?=[a-z])");

    /** 控制字符，保留 \n(0x0A) 与 \t(0x09)——它们是结构信息，不是噪声 */
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]");

    /** 零宽字符：BOM、零宽空格/连接符，肉眼不可见但占长度、干扰分词 */
    private static final Pattern ZERO_WIDTH = Pattern.compile("[\\uFEFF\\u200B\\u200C\\u200D]");

    /** 行尾空白（空格/Tab 后紧跟换行） */
    private static final Pattern TRAILING_BLANK = Pattern.compile("[ \\t]+\\n");

    /** 三个及以上连续换行压成一个空行 */
    private static final Pattern MULTI_BLANK_LINE = Pattern.compile("\\n{3,}");

    /** 全角空格，HTML/中文 PDF 里极常见 */
    private static final char IDEOGRAPHIC_SPACE = '\u3000';

    /** 不换行空格（&nbsp;） */
    private static final char NO_BREAK_SPACE = '\u00A0';

    /**
     * 一段文本的最低有效长度，短于此值按噪声丢弃
     *
     * <p>给默认值而不是让占位符裸奔：配置中心少了这一项时，裸占位符会让整个服务
     * 启动失败（Could not resolve placeholder），而"清洗阈值缺失"远够不上启动级故障。
     */
    @Value("${rag.ingest.min-chunk-length:50}")
    private int minChunkLength;

    /**
     * 规整文本：只处理字符层面，<b>不判断长度</b>
     *
     * @param text 解析器产出的原始文本，允许 null
     * @return 规整后的文本；入参为 null 或全空白时返回空串（不返回 null，让调用方少一次判空）
     */
    public String normalize(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        // ① 统一换行符：\r\n 与老式 \r 都收敛成 \n，否则后面按 \n 写的规则会漏掉带 \r 的行
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');

        // ② 连字符断行必须最先合并：一旦先把换行压掉，"-" 和后半截单词就再也接不回去
        normalized = HYPHEN_LINE_BREAK.matcher(normalized).replaceAll("");

        normalized = CONTROL_CHARS.matcher(normalized).replaceAll("");
        normalized = ZERO_WIDTH.matcher(normalized).replaceAll("");

        normalized = normalized.replace(IDEOGRAPHIC_SPACE, ' ').replace(NO_BREAK_SPACE, ' ');

        normalized = TRAILING_BLANK.matcher(normalized).replaceAll("\n");
        normalized = MULTI_BLANK_LINE.matcher(normalized).replaceAll("\n\n");

        return normalized.strip();
    }

    /**
     * 文本是否短到应当作噪声丢弃（页眉、页码、空白页）
     *
     * @param text 已经过 {@link #normalize(String)} 的文本，允许 null
     * @return true 表示过短，应丢弃
     */
    public boolean isTooShort(String text) {
        return text == null || text.strip().length() < minChunkLength;
    }

    /**
     * 当前阈值，供调用方写日志用——不要把数字硬编码进提示语，配置一改就对不上
     *
     * @return 阈值字符数
     */
    public int getMinChunkLength() {
        return minChunkLength;
    }
}
