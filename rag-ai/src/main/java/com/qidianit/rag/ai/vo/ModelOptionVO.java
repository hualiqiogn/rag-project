package com.qidianit.rag.ai.vo;

import lombok.Data;

/**
 * 模型下拉项
 *
 * <p>只给四个字段：下拉框真正要用的就是"显示什么、传什么、能不能选"。
 * 把整个 {@link ModelVO} 返给下拉，等于每次开下拉都传一遍维度、温度、
 * 备注这些用不上的字段——列表页一次几十条，纯属浪费带宽。
 *
 * @author 戴着假发的程序员
 */
@Data
public class ModelOptionVO {

    /** 模型主键，提交时回传这个值 */
    private Long id;

    /** 显示名称 */
    private String modelName;

    /** 调用名称，下拉里跟在名称后面做副标题 */
    private String modelCode;

    /** 厂商 */
    private String provider;

    /** 类型：1 对话 2 向量 3 重排 */
    private Integer modelType;

    /** 是否已配置 Key；没配的模型即使出现在下拉里也调不通，前端置灰 */
    private Boolean hasKey;
}
