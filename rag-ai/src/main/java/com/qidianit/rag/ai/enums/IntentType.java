package com.qidianit.rag.ai.enums;

/**
 * 意图分类结果。
 *
 * <p>分四类而不是"要不要检索"一个布尔值：{@link #CLARIFY} 连生成都不做，
 * 和 {@link #CHITCHAT} 混在一起，就得在生成完再判断"这句是不是反问"，白多一次调用。
 *
 * @author 戴着假发的程序员
 */
public enum IntentType {

    /** 知识库问答：唯一走完整 RAG 链路的分支 */
    KB_QA("kb_qa", "知识库问答"),

    /** 闲聊：不检索，直接用小模型答；回答里不该出现任何引用编号 */
    CHITCHAT("chitchat", "闲聊"),

    /** 超出范围：不检索，说明边界并给建议（如实时天气、股票、写诗） */
    OUT_OF_SCOPE("oos", "超出范围"),

    /** 需要澄清：不检索、不生成，返回反问文案与候选问题 */
    CLARIFY("clarify", "需要澄清");

    private final String code;

    private final String label;

    IntentType(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    /**
     * 按落库值找枚举
     *
     * @param code 落库值，如 kb_qa
     * @return 对应枚举；找不到返回 null（落库前由调用方兜底成 kb_qa）
     */
    public static IntentType of(String code) {
        if (code == null) {
            return null;
        }
        for (IntentType type : values()) {
            if (type.code.equalsIgnoreCase(code.trim())) {
                return type;
            }
        }
        return null;
    }
}
