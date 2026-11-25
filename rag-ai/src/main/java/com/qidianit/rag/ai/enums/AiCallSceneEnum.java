package com.qidianit.rag.ai.enums;

/**
 * 模型调用场景（对应 ai_call_log.scene）
 *
 * <p>与 {@link SceneTypeEnum} 的成员一一对应（名字相同，编码相同）：
 * 一个是"业务视角的场景"，一个是"记账视角的场景"，故意保持一致，
 * 台账与成本报表才能按同一个 key 对齐，不用维护一张映射表。
 *
 * <p>表里存的是 {@code code} 字符串，加场景不需要改表结构；
 * 但新增成员时记得同步 {@link SceneTypeEnum} 与场景种子数据。
 *
 * @author 戴着假发的程序员
 */
public enum AiCallSceneEnum {

    /** 主回答生成：走对话模型，token 由模型返回的 usage 给出 */
    CHAT("chat", "对话生成"),

    /** 问题改写：多轮指代消解，是独立的一次小模型调用 */
    REWRITE("rewrite", "问题改写"),

    /** 答案审核：小模型裁判，判定回答是否有据 */
    AUDIT("audit", "答案审核"),

    /** 问句向量化：embedding 接口不返回 usage，token 按字符数估算 */
    EMBEDDING("embedding", "问句向量化"),

    /** 检索重排：对召回结果重新打分 */
    RERANK("rerank", "检索重排");

    private final String code;

    private final String desc;

    AiCallSceneEnum(String code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    /**
     * 取场景编码（落库值）
     *
     * @return 场景编码，如 chat
     */
    public String getCode() {
        return code;
    }

    /**
     * 取场景中文说明（日志与报表展示用）
     *
     * @return 场景说明
     */
    public String getDesc() {
        return desc;
    }
}
