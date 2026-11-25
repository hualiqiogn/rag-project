package com.qidianit.rag.ai.enums;

/**
 * 模型调用场景（对应 ai_model_scene.scene、ai_call_log.scene）
 *
 * <p>场景是"业务动作"，类型是"模型能力"，两者不是一回事：
 * 对话生成和答案改写都要对话模型，但它们的成本、可降级性完全不同
 * （改写挂了大不了不改写，主回答挂了这次问答就废了），所以必须分开配。
 * 因此这里用 {@code modelType} 把场景和类型挂起来，绑定模型时校验用得上。
 *
 * <p>只列真实存在的五类。加场景要同时考虑三件事：绑定表的种子、
 * 调用点的枚举引用、ai_call_log 里的历史数据口径——不是加一行就完事。
 *
 * @author 戴着假发的程序员
 */
public enum SceneTypeEnum {

    /** 主回答生成：整条链路的终点，挂了这次问答就失败 */
    CHAT("chat", "对话生成", "基于检索到的资料生成最终回答", ModelTypeEnum.CHAT),

    /** 问题改写：多轮指代消解，失败可以退回原问题继续检索（阶段 5） */
    REWRITE("rewrite", "问题改写", "把口语化、带指代的问句改写成便于检索的句子", ModelTypeEnum.CHAT),

    /** 答案审核：小模型裁判回答是否有据（阶段 5） */
    AUDIT("audit", "答案审核", "判定回答是有据可依、部分有据还是编造", ModelTypeEnum.CHAT),

    /** 问句向量化：必须与建库时的模型一致，不可降级 */
    EMBEDDING("embedding", "问句向量化", "把问句转成向量，用于 pgvector 余弦检索", ModelTypeEnum.EMBEDDING),

    /** 检索重排：只做优化，失败直接跳过（阶段 4） */
    RERANK("rerank", "检索重排", "对召回结果重新打分，提升排序质量", ModelTypeEnum.RERANK);

    private final String code;

    private final String label;

    private final String description;

    private final ModelTypeEnum modelType;

    SceneTypeEnum(String code, String label, String description, ModelTypeEnum modelType) {
        this.code = code;
        this.label = label;
        this.description = description;
        this.modelType = modelType;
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
     * 取场景名称
     *
     * @return 场景名称，如 对话生成
     */
    public String getLabel() {
        return label;
    }

    /**
     * 取场景说明（场景配置页展示用）
     *
     * @return 一句话说明
     */
    public String getDescription() {
        return description;
    }

    /**
     * 取该场景需要的模型类型
     *
     * @return 模型类型
     */
    public ModelTypeEnum getModelType() {
        return modelType;
    }

    /**
     * 按编码反查场景
     *
     * @param code 场景编码
     * @return 对应枚举；不认识时返回 null
     */
    public static SceneTypeEnum of(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (SceneTypeEnum scene : values()) {
            if (scene.code.equals(code)) {
                return scene;
            }
        }
        return null;
    }
}
