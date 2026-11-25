package com.qidianit.rag.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.qidianit.rag.ai.enums.IntentType;
import lombok.Data;

import java.util.List;

/**
 * 意图识别结果。
 *
 * <p>{@code @JsonIgnoreProperties(ignoreUnknown = true)} 是必须的：
 * 模型经常自作主张多给几个字段（confidence、reason、category……），
 * 不加这个注解，一个多余的字段就让整次解析失败，退化成"全部按 kb_qa 处理"。
 *
 * @author 戴着假发的程序员
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class IntentResult {

    /** kb_qa / chitchat / oos / clarify */
    private String intent;

    /** 是否需要澄清（模型判断 + 规则判断取并集） */
    private boolean needClarify;

    /** 反问文案，needClarify 为 true 时才有 */
    private String clarifyQuestion;

    /** 候选理解，前端渲染成可点击按钮；必须是完整的问题而不是词语 */
    private List<String> clarifyOptions;

    /**
     * 转成枚举
     *
     * @return 对应意图；无法识别时返回 null，由调用方决定兜底方向
     */
    public IntentType type() {
        IntentType type = IntentType.of(intent);
        if (type == null) {
            return null;
        }
        // 模型说"需要澄清"时，即使 intent 给的是 kb_qa，也以澄清为准
        return needClarify ? IntentType.CLARIFY : type;
    }

    /**
     * 规则层的快捷构造，不走 JSON
     *
     * @param type 意图类型
     * @return 只带 intent 的结果
     */
    public static IntentResult of(IntentType type) {
        IntentResult result = new IntentResult();
        result.setIntent(type.getCode());
        return result;
    }

    /**
     * 澄清结果的快捷构造
     *
     * @param question 反问文案
     * @param options  候选理解，可为空列表
     * @return 带反问与候选的澄清结果
     */
    public static IntentResult clarify(String question, List<String> options) {
        IntentResult result = new IntentResult();
        result.setIntent(IntentType.CLARIFY.getCode());
        result.setNeedClarify(true);
        result.setClarifyQuestion(question);
        result.setClarifyOptions(options);
        return result;
    }
}
