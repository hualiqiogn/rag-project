package com.qidianit.rag.ai.vo;

import lombok.Data;

/**
 * 场景用量明细统计（按场景 + 模型聚合）
 *
 * <p>比 {@link SceneShareVO} 多一层模型维度，用来回答"这个场景的 token
 * 到底花在哪个模型上"——降级链配得不合理时，这张表一眼能看出来。
 *
 * @author 戴着假发的程序员
 */
@Data
public class SceneStatsVO {

    /** 场景编码：chat / embedding / rewrite / audit / rerank */
    private String scene;

    /** 场景中文名（Service 按枚举映射，前端直接展示） */
    private String sceneName;

    /** 实际调用的模型编码 */
    private String modelCode;

    /** 调用次数 */
    private Long calls;

    /** token 合计 */
    private Long tokens;

    /** 平均耗时（毫秒） */
    private Long avgCostMillis;
}
