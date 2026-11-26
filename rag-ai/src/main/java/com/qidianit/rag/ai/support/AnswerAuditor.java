package com.qidianit.rag.ai.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qidianit.rag.ai.dto.AuditResult;
import com.qidianit.rag.ai.dto.ChatResult;
import com.qidianit.rag.ai.enums.SceneTypeEnum;
import com.qidianit.rag.ai.vo.ReferenceVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 答案审核器：L1 规则校验（纯 Java）→ L2 模型裁判 →（未通过）打回重写一次
 *
 * <p>system prompt 是"请求"，不是"检查"——它要求模型别编造，但没有任何机制
 * 在编造<b>发生后</b>发现它。审核补的就是这个事后发现：
 * <ol>
 *   <li><b>L1</b>：答案过短、引用编号越界、有资料却输出兜底话术。
 *       纯 Java 正则，零模型调用，能拦下最"硬"的一类事故（引用 [7] 但资料只有 5 条）；</li>
 *   <li><b>L2</b>：判"内容是否只来源于资料"。语义层面的问题规则写不出来，交给模型裁判；</li>
 *   <li><b>重写</b>：带着审核意见重新生成一次。只给一次机会——再循环下去就是
 *       "裁判↔重写"打乒乓，成本翻倍还未必收敛。</li>
 * </ol>
 *
 * <p><b>失败语义是"跳过"，与 rerank 对齐</b>：审核是质检不是业务，
 * 裁判挂了把所有回答拦死，用户看到的全是"审核失败"——质检系统比事故本身更糟。
 *
 * @author 戴着假发的程序员
 */
@Component
public class AnswerAuditor {

    private static final Logger log = LoggerFactory.getLogger(AnswerAuditor.class);

    /**
     * 匹配 [1] [2] [12] 这类引用编号。
     *
     * <p>全角［］也要防——中文输入法语境下模型偶尔输出全角括号，
     * 漏了它就是漏掉一类编造。正则放这里不放前端：前端只能"发现编造"（点不了），
     * 后端才能"处理编造"（打回重写），检查发生在离数据最近的地方。
     */
    private static final Pattern CITE = Pattern.compile("[\\[［](\\d{1,2})[\\]］]");

    /** L2 裁判的系统提示：三条豁免规则是灵魂，没有它们"把段落整理成列表"都会被判成幻觉 */
    private static final String AUDIT_SYSTEM = """
            你是答案审核员。给你一个问题、若干条参考资料、一个待审核的回答。
            判断回答是否只依据参考资料作答。

            判定标准：
            - grounded：回答的所有事实性内容都能在资料中找到出处
            - partially：主干来自资料，但有个别补充（如举例、常识扩展）没有出处
            - hallucination：回答包含资料中不存在的关键事实（数据、结论、步骤）

            规则：
            1. 只输出 JSON，不要解释：{"verdict":"grounded|partially|hallucination","reason":"一句话"}
            2. 闲聊寒暄、格式调整（列表化、换措辞）不算编造
            3. 回答与资料矛盾才算 hallucination，资料没提但属常识的不算
            """;

    /** L1 拦截的答案最小长度：比这更短基本是模型抽风的兜底信号 */
    private static final int MIN_ANSWER_LENGTH = 10;

    /** 裁判输入里每条资料截断到这个字数：裁判只判断"出处"，不需要通读全文 */
    private static final int CONTEXT_ABBREVIATE = 300;

    /** 整个裁判输入的上限：超长问题兜底截断，成本可控 */
    private static final int USER_ABBREVIATE = 8000;

    private final AiChatGateway gateway;

    private final PromptBuilder promptBuilder;

    private final ObjectMapper objectMapper;

    public AnswerAuditor(AiChatGateway gateway, PromptBuilder promptBuilder, ObjectMapper objectMapper) {
        this.gateway = gateway;
        this.promptBuilder = promptBuilder;
        this.objectMapper = objectMapper;
    }

    /**
     * 引用校验：答案里出现的每一个编号，都必须落在 1..refCount 区间内
     *
     * @param answer   待审答案
     * @param refCount 引用条数
     * @return 越界的编号列表；空 = 通过。
     *         返回列表而不是 boolean——前端要展示"引用 [7] 不存在"，
     *         打回重写的 Prompt 也要点名，错误详情必须传下去
     */
    public List<Integer> checkCitations(String answer, int refCount) {
        if (answer == null || answer.isBlank()) {
            return List.of();
        }
        List<Integer> bad = new ArrayList<>();
        Matcher matcher = CITE.matcher(answer);
        while (matcher.find()) {
            int n = Integer.parseInt(matcher.group(1));
            // 编号从 1 开始；超出实际条数就是编造
            if (n < 1 || n > refCount) {
                if (!bad.contains(n)) {
                    bad.add(n);
                }
            }
        }
        return bad;
    }

    /**
     * L1 主入口：三条规则，任意一条不过就拦下
     *
     * <p>敏感词规则留了位置但没实现：词表要从 sys_dict 取（键 = audit_sensitive_words），
     * 项目级词表不该硬编码进 Java。等字典里真维护了词表，这里加一条 contains 循环即可。
     *
     * @param answer 待审答案
     * @param refs   引用列表
     * @return 审核结果
     */
    public AuditResult ruleCheck(String answer, List<ReferenceVO> refs) {
        // ① 空答案 / 过短：模型抽风的兜底信号
        if (answer == null || answer.strip().length() < MIN_ANSWER_LENGTH) {
            return AuditResult.fail(answer, "答案过短或为空", "hallucination");
        }
        // ② 引用编号越界：答案写了 [7]，references 只有 5 条——前端点击会直接 undefined
        if (refs != null) {
            List<Integer> bad = checkCitations(answer, refs.size());
            if (!bad.isEmpty()) {
                return AuditResult.fail(answer, "引用编号不存在: " + bad
                        + "（资料只有 " + refs.size() + " 条）", "hallucination");
            }
        }
        // ③ 兜底话术误报：有资料却输出"没有找到相关内容"，说明上下文可能没拼进 Prompt
        if (refs != null && !refs.isEmpty() && answer.contains("没有找到与问题相关")) {
            return AuditResult.fail(answer, "有资料却输出兜底话术（上下文可能没拼进 Prompt）", "partially");
        }
        return AuditResult.ok(answer);
    }

    /**
     * L2 裁判：判"内容是否只来自资料"
     *
     * <p>宽容解析：模型偶尔输出非 JSON，截取 {} 段、字段缺失按 grounded（放行）处理。
     * 宁可漏放，不可错杀——错杀的代价是用户永远拿不到回答。
     *
     * @param question  问题
     * @param answer    待审答案
     * @param refs      引用列表
     * @param sessionId 会话业务 ID（记账用）
     * @return 审核结果；partially 放行但带标记（用户有权知道"部分内容超出资料"）
     */
    public AuditResult judge(String question, String answer, List<ReferenceVO> refs, String sessionId) {
        StringBuilder context = new StringBuilder(1024);
        if (refs != null) {
            for (ReferenceVO reference : refs) {
                context.append('[').append(reference.getChunkId()).append("] ")
                        .append(abbreviate(reference.getContent(), CONTEXT_ABBREVIATE))
                        .append('\n');
            }
        }
        String user = "【问题】" + question + "\n\n【资料】\n" + context
                + "\n\n【待审核回答】\n" + answer;

        try {
            List<Message> messages = List.of(
                    new SystemMessage(AUDIT_SYSTEM),
                    new UserMessage(abbreviate(user, USER_ABBREVIATE)));
            // 裁判走 AUDIT 场景的降级链；modelId 传 null 表示用户不指定，由场景路由决定
            ChatResult result = gateway.call(null, SceneTypeEnum.AUDIT, sessionId, new Prompt(messages));
            String text = result.getResponse().getResult().getOutput().getText();
            if (text == null) {
                throw new IllegalStateException("审核裁判返回为空");
            }
            // 裁判有时吐纯文本或漏花括号：indexOf 返回 -1 时 substring(-1, 0)
            // 会抛异常，被外层 catch 吞成"调用失败→放行"，L2 就白跑了。
            // 这里显式校验，日志里能区分"解析失败"和"调用失败"。
            int open = text.indexOf('{');
            int close = text.lastIndexOf('}');
            if (open < 0 || close <= open) {
                throw new IllegalStateException("审核裁判返回非 JSON：" + abbreviate(text, 120));
            }
            String json = text.substring(open, close + 1);
            JsonNode node = objectMapper.readTree(json);
            String verdict = node.path("verdict").asText("grounded");
            String reason = node.path("reason").asText("");
            if ("hallucination".equals(verdict)) {
                return AuditResult.fail(answer, reason, verdict);
            }
            if ("partially".equals(verdict)) {
                // 部分编造：放行，但标记给前端提示
                AuditResult partial = AuditResult.ok(answer);
                partial.setVerdict(verdict);
                partial.setProblem(reason);
                return partial;
            }
            return AuditResult.ok(answer);
        } catch (Exception e) {
            log.warn("审核裁判调用失败，放行（跳过语义）：{}", e.getMessage());
            return AuditResult.ok(answer);
        }
    }

    /**
     * 完整审核：L1 规则 → L2 裁判 →（未通过）打回重写一次
     *
     * <p>L2 只在 L1 通过时才跑——L1 都不过的答案没有裁判价值，先省一次模型调用。
     * 重写后只跑 L1 + 标记，不再进 L2——避免"裁判↔重写"无限循环。
     *
     * <p>返回的 AuditResult 里 answer 已经是"最终该给用户的答案"，
     * 调用方直接 {@code answer = r.getAnswer()} 就行，不用自己判断用的是哪版。
     *
     * @param sessionId 会话业务 ID
     * @param question  问题
     * @param answer    待审答案
     * @param refs      引用列表
     * @param regenCall 重写用的生成逻辑，由调用方提供（保持与主回答相同的模型选择）
     * @return 最终答案 + 最后一次判定。重写后仍不通过的，带标记放行（不再重试）
     */
    public AuditResult auditAndFix(String sessionId, String question, String answer,
                                   List<ReferenceVO> refs,
                                   Function<List<Message>, ChatResult> regenCall) {
        String original = answer;
        // 1. L1
        AuditResult result = ruleCheck(answer, refs);
        if (result.isPass()) {
            // 2. L2 只在 L1 通过时才跑
            result = judge(question, answer, refs, sessionId);
            if (!result.isPass()) {
                log.info("L2 判定不通过 problem={} sessionId={}", result.getProblem(), sessionId);
                answer = rewriteOnce(question, refs, regenCall, result.getProblem());
                result = ruleCheck(answer, refs);
            }
        } else {
            log.info("L1 拦下 problem={} sessionId={}", result.getProblem(), sessionId);
            // 引用越界这种结构错误，重写很可能修好（把编号要求说重一点）
            answer = rewriteOnce(question, refs, regenCall, result.getProblem());
            result = ruleCheck(answer, refs);
        }
        // 到这里只有三种结局：一次过审 / 重写救回来 / 重写没救回来（带标记放行）
        result.setAnswer(answer);
        result.setFixed(!answer.equals(original));
        return result;
    }

    /**
     * 带着审核意见重写一次。重写本身也走 gateway——记账在 gateway 里自动完成
     *
     * @param question  问题
     * @param refs      引用列表
     * @param regenCall 调用方提供的生成逻辑
     * @param problem   上一次没通过的原因，点名让模型修正
     * @return 重写后的答案
     */
    private String rewriteOnce(String question, List<ReferenceVO> refs,
                               Function<List<Message>, ChatResult> regenCall, String problem) {
        String fix = "上一版回答存在以下问题，请修正后重新回答：\n" + problem
                + "\n要求：只依据资料作答；引用编号只能使用 1 到 " + (refs == null ? 0 : refs.size()) + "。";
        List<Message> messages = List.of(
                new SystemMessage(promptBuilder.system()),
                new UserMessage(promptBuilder.buildContext(refs)
                        + "\n【用户问题】\n" + question
                        + "\n\n【上一版回答及问题】\n" + fix));
        ChatResult result = regenCall.apply(messages);
        return result.getResponse().getResult().getOutput().getText();
    }

    /**
     * 截断到指定长度，超长补省略号
     *
     * @param s   原文，允许 null
     * @param max 最大长度
     * @return 截断后的文本
     */
    private String abbreviate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
