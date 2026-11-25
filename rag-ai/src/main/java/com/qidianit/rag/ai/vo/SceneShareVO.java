package com.qidianit.rag.ai.vo;

import lombok.Data;

/**
 * 场景调用占比
 *
 * @author 戴着假发的程序员
 */
@Data
public class SceneShareVO {

    /** 场景编码：chat / rewrite / audit / embedding / rerank */
    private String scene;

    /** 场景名称（后端按枚举映射好，前端不用再配映射表） */
    private String sceneName;

    /** 累计 token */
    private Long tokens;

    /** 调用次数 */
    private Long calls;

    /** 平均单次 token = tokens / calls；calls 为 0 时给 0 */
    private Long avgTokens;

    /** 失败次数 */
    private Long failCalls;

    /** token 占比 0~1（全场景合计为分母） */
    private Double percent;
}
