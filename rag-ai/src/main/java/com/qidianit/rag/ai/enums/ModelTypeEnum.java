package com.qidianit.rag.ai.enums;

/**
 * 模型类型（对应 ai_model.model_type）
 *
 * <p>为什么要有这个枚举：模型类型决定"这个模型能干什么活"，
 * 路由层拿它做第一道校验（对话场景不能绑向量模型），前端拿它做下拉筛选。
 * 三处如果各写各的数字 1/2/3，漏改一处就会把向量模型绑到对话场景上，
 * 调用时才报"没有 chat 能力"，排查要翻三层。
 *
 * @author 戴着假发的程序员
 */
public enum ModelTypeEnum {

    /** 对话模型：ChatModel，能接 Prompt 出文本 */
    CHAT(1, "对话模型"),

    /** 向量模型：EmbeddingModel，只能把文本变成 float[]，不能对话 */
    EMBEDDING(2, "向量模型"),

    /** 重排序模型：Rerank，对召回结果重新打分（阶段 4 启用） */
    RERANK(3, "重排模型");

    private final Integer code;

    private final String label;

    ModelTypeEnum(Integer code, String label) {
        this.code = code;
        this.label = label;
    }

    /**
     * 取类型码（落库值）
     *
     * @return 1 对话 / 2 向量 / 3 重排
     */
    public Integer getCode() {
        return code;
    }

    /**
     * 取类型名称（前端展示与报错文案）
     *
     * @return 类型名称
     */
    public String getLabel() {
        return label;
    }

    /**
     * 按类型码反查枚举
     *
     * <p>反查失败返回 null 而不是抛异常：这个方法的调用点都在"校验用户输入"，
     * 由调用方决定是忽略还是报错，枚举自己不该替业务做决定。
     *
     * @param code 类型码
     * @return 对应枚举；不认识时返回 null
     */
    public static ModelTypeEnum of(Integer code) {
        if (code == null) {
            return null;
        }
        for (ModelTypeEnum type : values()) {
            if (type.code.equals(code)) {
                return type;
            }
        }
        return null;
    }
}
