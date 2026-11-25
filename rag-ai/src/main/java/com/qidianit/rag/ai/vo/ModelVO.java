package com.qidianit.rag.ai.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 大模型列表 / 详情展示对象
 *
 * <p><b>为什么只有 apiKeyMask 没有 apiKey</b>：Key 是花钱的东西，
 * 一旦出现在响应体里，就会出现在浏览器 Network 面板、前端日志、用户截图里。
 * 前端只需要知道"配没配"和"是哪一把"，不需要知道明文——
 * 这也是编辑弹窗里 Key 输入框必须留空的原因。
 *
 * @author 戴着假发的程序员
 */
@Data
public class ModelVO {

    /** 主键 */
    private Long id;

    /** 显示名称 */
    private String modelName;

    /** 调用名称 */
    private String modelCode;

    /** 厂商 */
    private String provider;

    /** 类型：1 对话 2 向量 3 重排 */
    private Integer modelType;

    /** 接口地址 */
    private String baseUrl;

    /** 打码后的 Key，如 sk-****abcd；没配 Key 时为 null */
    private String apiKeyMask;

    /** 是否已配置 Key：前端据此显示"未配置"并提示去录入 */
    private Boolean hasKey;

    /** 向量维度 */
    private Integer dimension;

    /** 温度 */
    private BigDecimal temperature;

    /** 核采样阈值 */
    private BigDecimal topP;

    /** 最大输出 token */
    private Integer maxTokens;

    /** 是否同类型默认模型：0 否 1 是 */
    private Integer isDefault;

    /** 状态：0 启用 1 停用 */
    private Integer status;

    /** 备注 */
    private String remark;

    /** 创建时间 */
    private LocalDateTime createTime;
}
