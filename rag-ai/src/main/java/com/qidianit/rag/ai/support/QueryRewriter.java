package com.qidianit.rag.ai.support;

import com.qidianit.rag.ai.dto.ChatResult;
import com.qidianit.rag.ai.entity.ChatMessage;
import com.qidianit.rag.ai.enums.SceneTypeEnum;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 指代改写：把"它怎么配置"补成"Java 注解怎么配置"，让这句话能独立检索。
 *
 * <p>只做一件事，不扩写、不拆解、不做富化。扩写会让检索跑偏（5 个 chunk 只覆盖
 * 扩写后的一小部分），拆解需要多路召回 + RRF 才配套，放到后面的模块。
 *
 * <p>失败一律返回原问题：改写是"锦上添花"，不能因为模型抽风把能答的问题改坏。
 * 尤其不能返回空串——空 query 拿去向量化，召回的是一批语义无关的块，比不改写糟得多。
 *
 * @author 戴着假发的程序员
 */
@Component
public class QueryRewriter {

    private static final Logger log = LoggerFactory.getLogger(QueryRewriter.class);

    /**
     * 指代词表。
     *
     * <p>"第X条/第X点/第X步"必须单列：多轮里"上面第二条是什么"是最典型的指代，
     * 但这句话一个字都不含"它"。
     */
    private static final Pattern PRONOUN = Pattern.compile(
            "它|他|她|这个|那个|这些|那些|上述|上面|刚才|之前|前面|前者|后者|该|此|这条|那条"
                    + "|第[一二三四五六七八九十\\d]+(条|个|点|步|项)");

    /**
     * 复合问题的正则：满足任一条就值得拆。
     *
     * <p>这条正则不是精确判断，是<b>便宜的第一道筛子</b>：
     * 对比句（"数据库和缓存有什么区别"）会被误拆、伪复合（"Nacos 和 Gateway 的关系"）
     * 会被误拆——误拆的代价在检索层兜住（任一路召回为空就回退整句重查），
     * 不值得为它再花一次模型调用去判"该不该拆"。
     */
    private static final Pattern COMPOUND = Pattern.compile(
            "以及|还有|分别|同时|另外|并且|和.{2,}?(怎么|如何|什么|为什么)|？.*？");

    /** 拆解的系统提示：与 rewrite 的职责不同，绝不混在同一个 Prompt 里 */
    private static final String DECOMPOSE_SYSTEM = """
            你是检索式拆解器。把用户的一句话拆成 1~3 个独立的检索式。

            规则：
            1. 每个检索式只包含一个主题，脱离上下文也能独立检索
            2. 保留用户的原词（术语、产品名不要换说法）
            3. 单一主题的问题原样输出一行，不要强拆
            4. 每行一个检索式，最多 3 行，不要编号、不要解释、不要空行
            """;

    /** 指代改写的系统提示：只补全代词，不扩写 */
    private static final String SYSTEM = """
            你是查询改写器。把用户的最新问题改写成一句话，使这句话脱离对话历史也能被检索。

            规则：
            1. 只补全代词和省略，不扩写、不改原意、不加任何原文没有的背景知识
            2. 已经能独立理解的问题，原样输出
            3. 只输出改写后的那一句话，不要解释、不要引号、不要"改写后："前缀

            示例：
            历史：用户问"Java 注解是什么"，助手解释了注解的定义与作用
            最新问题：它和注释有什么区别
            输出：Java 注解和注释有什么区别
            """;

    private final AiChatGateway gateway;

    /** 改写开关 */
    @Value("${rag.rewrite.enabled:true}")
    private boolean enabled;

    /** 改写时参考最近几轮原文 */
    @Value("${rag.rewrite.max-history-rounds:2}")
    private int maxHistoryRounds;

    /** 改写结果超过原文这个倍数就判为"模型在扩写"，丢弃 */
    @Value("${rag.rewrite.max-expand-ratio:4}")
    private int maxExpandRatio;

    /** 拆解开关：false 时永远返回单元素列表 */
    @Value("${rag.rewrite.decompose.enabled:true}")
    private boolean decomposeEnabled;

    /** 少于这个字数不拆（"注解和注释"这种短句拆了没意义） */
    @Value("${rag.rewrite.decompose.min-length:12}")
    private int decomposeMinLength;

    /** 拆出的检索式上限 */
    @Value("${rag.rewrite.decompose.max-queries:3}")
    private int decomposeMaxQueries;

    public QueryRewriter(AiChatGateway gateway) {
        this.gateway = gateway;
    }

    /**
     * 改写一次提问
     *
     * <p>触发条件从严：没有历史不可能有指代、问题短于 8 字才查指代词表、开关关闭——
     * 三者任一成立都直接返回原问题，不花那次调用。
     *
     * @param question  用户提问原文
     * @param recent    最近几轮历史（时间正序，可为空）
     * @param sessionId 会话业务 ID，仅用于记账
     * @return 可直接用于检索的 query。无需改写、改写失败、开关关闭时返回原问题
     */
    public String rewrite(String question, List<ChatMessage> recent, String sessionId) {
        String q = question == null ? "" : question.trim();

        if (!enabled || recent == null || recent.isEmpty()) {
            return q;
        }
        // 没有指代词且长度正常的问题，改写是白花钱
        if (!PRONOUN.matcher(q).find() && q.length() > 8) {
            return q;
        }

        try {
            List<Message> messages = new ArrayList<>();
            messages.add(new SystemMessage(SYSTEM));

            // 历史进 Prompt 前必须截断：助手上一轮可能答了 800 字，整段塞进去
            // 改写输入就 1000+ token——比生成还贵，而改写只需要知道"上一轮在聊什么"
            int keep = Math.max(1, maxHistoryRounds) * 2;
            int from = Math.max(0, recent.size() - keep);
            for (ChatMessage message : recent.subList(from, recent.size())) {
                if ("user".equals(message.getMsgRole())) {
                    messages.add(new UserMessage(abbreviate(message.getContent(), 300)));
                } else {
                    messages.add(new AssistantMessage(abbreviate(message.getContent(), 300)));
                }
            }
            messages.add(new UserMessage("最新问题：" + q));

            ChatResult result = gateway.call(null, SceneTypeEnum.REWRITE, sessionId, new Prompt(messages));
            String out = clean(extract(result));

            // 三道防线：任何一条不过，回退原问题（不是回退空）
            if (out.isBlank() || out.length() < 2) {
                log.info("改写结果为空，回退原问题 sessionId={}", sessionId);
                return q;
            }
            if (out.equals(q)) {
                log.debug("改写结果与原文相同，视为无需改写 sessionId={}", sessionId);
                return q;
            }
            if (out.length() > q.length() * maxExpandRatio) {
                log.warn("改写结果过长（{} → {}），判为扩写并丢弃：{}",
                        q.length(), out.length(), abbreviate(out, 80));
                return q;
            }
            log.info("指代改写 sessionId={} ：{} → {}", sessionId, q, out);
            return out;
        } catch (Exception e) {
            log.warn("改写调用失败，回退原问题：{}", e.getMessage());
            return q;
        }
    }

    /**
     * 复合问题拆解：把一句话拆成 1~3 个单主题检索式
     *
     * <p>触发条件写死两条（显式连接词 / 多个问号）+ 长度门槛 12 字，
     * 正则命中不等于真的该拆——对比句、伪复合都会误命中。误拆的代价不在拆解层修，
     * 而在检索层兜：任一路召回为空就回退整句重查，这比把正则修到完美现实得多。
     *
     * <p>拆解是<b>硬失败</b>（少答一半），指代改述是<b>软失败</b>（多几条噪声），
     * 所以这里的失败处理比 rewrite 更保守：任何异常都回退整句，绝不返回空列表——
     * 空 query 拿去向量化召回落空，比不拆糟得多。
     *
     * @param question 用户提问（已是改写后的句子）
     * @return 检索式列表；不需要拆、拆解失败、开关关闭时为单元素列表（原句）
     */
    public List<String> decompose(String question) {
        String q = question == null ? "" : question.trim();

        // 触发条件任一不满足：不值得花那次调用
        if (!decomposeEnabled || q.length() < decomposeMinLength || !COMPOUND.matcher(q).find()) {
            return List.of(q);
        }

        try {
            List<Message> messages = new ArrayList<>();
            messages.add(new SystemMessage(DECOMPOSE_SYSTEM));
            messages.add(new UserMessage(q));

            ChatResult result = gateway.call(null, SceneTypeEnum.REWRITE, null, new Prompt(messages));
            List<String> queries = new ArrayList<>();
            for (String line : extract(result).split("\n")) {
                String cleaned = clean(line);
                if (cleaned.length() >= 2 && !queries.contains(cleaned)) {
                    queries.add(cleaned);
                }
                if (queries.size() >= Math.max(1, decomposeMaxQueries)) {
                    break;
                }
            }

            // 拆解空 / 模型把单一主题强拆成重复行：全部视为"不需要拆"
            if (queries.isEmpty()) {
                log.info("拆解结果为空，按单路处理：{}", abbreviate(q, 80));
                return List.of(q);
            }
            log.info("复合问题拆解：{} → {}", abbreviate(q, 60), queries);
            return queries;
        } catch (Exception e) {
            log.warn("拆解调用失败，回退整句：{}", e.getMessage());
            return List.of(q);
        }
    }

    /**
     * 从调用结果里取模型输出的正文，逐层判空
     *
     * @param result 网关返回
     * @return 输出正文；任何一层为空返回空串
     */
    private String extract(ChatResult result) {
        if (result == null || result.getResponse() == null
                || result.getResponse().getResult() == null
                || result.getResponse().getResult().getOutput() == null) {
            return "";
        }
        return result.getResponse().getResult().getOutput().getText();
    }

    /**
     * 清洗模型输出：去代码块标记、"改写后："前缀、首尾引号、只留第一段
     *
     * @param text 模型原始输出
     * @return 清洗后的单行文本
     */
    private String clean(String text) {
        if (text == null) {
            return "";
        }
        String s = text.trim();
        // 只取第一段（模型偶尔会带解释段落）
        int newline = s.indexOf('\n');
        if (newline > 0) {
            s = s.substring(0, newline).trim();
        }
        s = s.replaceAll("^```[a-zA-Z]*", "").replaceAll("```$", "").trim();
        s = s.replaceAll("^(改写后|改写结果|输出|答案)[:：]", "").trim();
        s = s.replaceAll("^[\"'“”‘’「」]", "").replaceAll("[\"'“”‘’「」]$", "").trim();
        return s;
    }

    /**
     * 压缩空白后截断
     *
     * @param s   原文
     * @param max 最大长度
     * @return 截断后的单行文本
     */
    private String abbreviate(String s, int max) {
        if (s == null) {
            return "";
        }
        String one = s.replaceAll("\\s+", " ");
        return one.length() <= max ? one : one.substring(0, max) + "…";
    }
}
