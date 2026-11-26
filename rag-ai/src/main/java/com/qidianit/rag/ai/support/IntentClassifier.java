package com.qidianit.rag.ai.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qidianit.rag.ai.dto.ChatResult;
import com.qidianit.rag.ai.dto.IntentResult;
import com.qidianit.rag.ai.entity.ChatMessage;
import com.qidianit.rag.ai.enums.IntentType;
import com.qidianit.rag.ai.enums.SceneTypeEnum;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 意图识别：判断这一句话该走哪条链路。
 *
 * <p>顺序是<b>规则 → 模型 → 兜底</b>，不是直接上模型：
 * 规则能挡掉最高频、最确定的那部分（"你好""谢谢""？"），
 * 挡不住才花一次调用。这一天三次调用里，最便宜的就是这一层。
 *
 * <p>失败方向必须不对称：解析失败一律回 {@link IntentType#KB_QA}。
 * 理由是两种误判的代价差了一个数量级——
 * 把知识库问题误判成闲聊，用户直接拿不到答案；
 * 把闲聊误判成知识库问题，只多花一次检索的钱。
 *
 * @author 戴着假发的程序员
 */
@Component
public class IntentClassifier {

    private static final Logger log = LoggerFactory.getLogger(IntentClassifier.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 寒暄白名单：去标点后<b>完全相等</b>才命中，不能用 contains */
    private static final Set<String> GREETINGS = Set.of(
            "你好", "您好", "hi", "hello", "在吗", "在不在", "有人吗",
            "谢谢", "多谢", "感谢", "再见", "拜拜", "晚安", "早上好", "下午好", "晚上好",
            "你是谁", "你叫什么", "你能做什么", "你会什么", "介绍一下你自己");

    private static final String SYSTEM = """
            你是意图分类器。判断用户最新这句话属于哪一类，只输出一行 JSON，不要解释、不要代码块。

            类别：
            - kb_qa：询问知识库里的知识（文档条款、技术概念、业务流程、产品规则、数据等）
            - chitchat：寒暄、打招呼、问你是谁、感谢、告别、与知识库无关的日常对话
            - oos：明确超出知识库范围（实时信息如天气/股价、创作类如写诗/写代码、
              与你自身能力无关的外部操作）

            同时判断是否需要澄清（needClarify），满足任一条即为 true：
            - 问题里用了"它/这个/那个/上面/刚才"等指代，但对话历史里找不到所指
            - 问题短到无法判断在问什么（如"那个呢""还有吗"）
            - 一个问题里有多个可能对象，答案会完全不同

            needClarify 为 true 时，clarifyQuestion 给一句简短反问（不超过 30 字），
            clarifyOptions 给 2~3 个可能的理解（每个不超过 20 字，是完整的问题而不是词语）。

            输出格式（严格）：
            {"intent":"kb_qa","needClarify":false,"clarifyQuestion":"","clarifyOptions":[]}
            """;

    private final AiChatGateway gateway;

    /** 总开关：false 时全部按"知识库问答"处理，一次模型调用都不花 */
    @Value("${rag.intent.enabled:true}")
    private boolean enabled;

    /** 小于这个字数直接走澄清（不调模型） */
    @Value("${rag.intent.min-length:4}")
    private int minLength;

    public IntentClassifier(AiChatGateway gateway) {
        this.gateway = gateway;
    }

    /**
     * 分类一次提问
     *
     * <p>澄清判断与分流合成一次调用：needClarify 是判断题、clarifyQuestion 是生成题，
     * 分开调就得把上下文传两遍，还多一次失败可能。
     *
     * @param question  本次提问原文
     * @param recent    最近几轮历史（时间正序，可为空）
     * @param sessionId 会话业务 ID，仅用于记账
     * @return 意图结果；任何解析失败都兜底为 kb_qa，绝不抛异常
     */
    public IntentResult classify(String question, List<ChatMessage> recent, String sessionId) {
        String q = question == null ? "" : question.trim();

        // 规则 1：太短，连"在问什么"都判不出来，直接澄清（0 成本）
        if (q.length() < minLength) {
            return IntentResult.clarify("你的问题有点短，能说得具体一点吗？", List.of());
        }

        // 规则 2：寒暄白名单（去标点后完全相等）
        // 用 contains 的话，"你好，请问年假怎么申请"会被判成闲聊直接不检索——规则分类最典型的事故
        if (GREETINGS.contains(stripPunct(q).toLowerCase())) {
            log.info("意图识别命中白名单 sessionId={} → chitchat", sessionId);
            return IntentResult.of(IntentType.CHITCHAT);
        }

        // 规则 3：开关关闭，全部按知识库问答
        if (!enabled) {
            return IntentResult.of(IntentType.KB_QA);
        }

        // 规则 4：模型分类
        try {
            List<Message> messages = new ArrayList<>();
            messages.add(new SystemMessage(SYSTEM));
            messages.add(new UserMessage(buildUserText(q, recent)));
            ChatResult result = gateway.call(null, SceneTypeEnum.REWRITE, sessionId, new Prompt(messages));

            String text = extract(result);
            IntentResult parsed = parse(text);
            if (parsed == null) {
                log.warn("意图 JSON 解析失败，兜底为 kb_qa。原始输出={}", abbreviate(text));
                return IntentResult.of(IntentType.KB_QA);
            }
            if (parsed.type() == null) {
                log.warn("意图值无法识别（{}），兜底为 kb_qa", parsed.getIntent());
                return IntentResult.of(IntentType.KB_QA);
            }
            IntentType type = parsed.type();
            // 澄清必须带文案，模型忘了给就退化成知识库问答，不能返回一个空的反问
            if (type == IntentType.CLARIFY
                    && (parsed.getClarifyQuestion() == null || parsed.getClarifyQuestion().isBlank())) {
                log.warn("判定澄清但没给反问文案，兜底为 kb_qa");
                return IntentResult.of(IntentType.KB_QA);
            }
            log.info("意图识别 sessionId={} → {} needClarify={}", sessionId, type.getCode(), parsed.isNeedClarify());
            return parsed;
        } catch (Exception e) {
            // rewrite 场景没配模型、Key 欠费、超时——全都不能把提问搞挂
            log.warn("意图识别调用失败，兜底为 kb_qa：{}", e.getMessage());
            return IntentResult.of(IntentType.KB_QA);
        }
    }

    /**
     * 拼给分类器的输入：只给最近两轮，多了没用还费 token
     *
     * @param question 最新问题原文
     * @param recent   最近几轮历史，时间正序
     * @return 【对话历史】+【最新问题】两段文本
     */
    private String buildUserText(String question, List<ChatMessage> recent) {
        StringBuilder builder = new StringBuilder(256);
        if (recent != null && !recent.isEmpty()) {
            builder.append("【对话历史】\n");
            int from = Math.max(0, recent.size() - 4);
            for (ChatMessage message : recent.subList(from, recent.size())) {
                builder.append("user".equals(message.getMsgRole()) ? "用户：" : "助手：")
                        .append(abbreviate(message.getContent())).append('\n');
            }
            builder.append('\n');
        }
        builder.append("【最新问题】\n").append(question);
        return builder.toString();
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
     * 解析模型输出的一行 JSON
     *
     * <p>模型爱加代码块（```json ... ```）和解释（"根据分析，答案是 {...}"），
     * 统一只取第一个 { 到最后一个 }。
     *
     * @param text 模型原始输出
     * @return 解析结果；空串、没有 JSON、反序列化失败都返回 null
     */
    private IntentResult parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        int left = text.indexOf('{');
        int right = text.lastIndexOf('}');
        if (left < 0 || right <= left) {
            return null;
        }
        try {
            return MAPPER.readValue(text.substring(left, right + 1), IntentResult.class);
        } catch (Exception e) {
            log.debug("意图 JSON 反序列化失败：{}", e.getMessage());
            return null;
        }
    }

    /**
     * 去掉中英文标点与空白（白名单比对用）
     *
     * @param s 原文
     * @return 去标点后的文本
     */
    private String stripPunct(String s) {
        return s.replaceAll("[\\p{Punct}\\s，。！？、；：“”‘’（）《》]", "");
    }

    /**
     * 截断到 60 字符（打日志用，防止模型输出刷屏）
     *
     * @param s 原文
     * @return 截断后的文本
     */
    private String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 60 ? s : s.substring(0, 60) + "…";
    }
}
