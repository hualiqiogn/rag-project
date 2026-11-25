package com.qidianit.rag.ai.vo;

import lombok.Data;

import java.util.List;

/**
 * 场景配置（一个场景 + 它绑定的一串模型）
 *
 * <p>场景列表整块返回，而不是前端先查场景枚举再逐个查绑定：
 * 五个场景、每个最多几条绑定，一次请求就能给全，
 * 分成六次请求只会让页面加载时闪五次骨架屏。
 *
 * @author 戴着假发的程序员
 */
@Data
public class SceneVO {

    /** 场景编码，如 chat */
    private String scene;

    /** 场景名称，如 对话生成 */
    private String label;

    /** 场景说明 */
    private String description;

    /** 该场景需要的模型类型：1 对话 2 向量 3 重排 */
    private Integer modelType;

    /** 已绑定的模型，按 sort 升序（第 1 个就是当前生效的） */
    private List<SceneModelVO> models;
}
