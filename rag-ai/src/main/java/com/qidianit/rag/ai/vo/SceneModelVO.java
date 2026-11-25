package com.qidianit.rag.ai.vo;

import lombok.Data;

/**
 * 场景里绑定的一个模型
 *
 * <p>带上 {@code hasKey} 是刻意的：场景里绑了模型但没填 Key，
 * 路由层会在 SQL 里直接把它过滤掉，用户看到的是"配了却不生效"。
 * 这个字段让页面能当场把"配了 Key 才能用"指出来。
 *
 * @author 戴着假发的程序员
 */
@Data
public class SceneModelVO {

    /** 所属场景，分组用 */
    private String scene;

    /** 模型主键 */
    private Long modelId;

    /** 显示名称 */
    private String modelName;

    /** 调用名称 */
    private String modelCode;

    /** 厂商 */
    private String provider;

    /** 是否已配置 Key */
    private Boolean hasKey;

    /** 同场景内的顺序，1 为当前生效 */
    private Integer sort;
}
