package com.qidianit.rag.ai.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 模型新增 / 修改入参
 *
 * <p>沿用本项目 Web 入参的 {@code XxxRequest} 命名，与 ingest 的 40+ 个入参一致。
 *
 * <p><b>{@code apiKey} 的语义随动作变化</b>：新增时必填，修改时留空表示
 * "保持原 Key 不变"。为什么不做成"留空即清空"——编辑弹窗回填时 Key 框是空的
 * （后端只给打码值），如果留空等于清空，用户改个温度就会把 Key 抹掉，
 * 而且不会报错，直到下次提问才炸。
 *
 * @author 戴着假发的程序员
 */
@Data
public class ModelRequest {

    /** 主键；新增不传，修改必传 */
    private Long id;

    /** 显示名称 */
    @NotBlank(message = "模型名称不能为空")
    @Size(max = 100, message = "模型名称不能超过 100 字")
    private String modelName;

    /** 调用名称 */
    @NotBlank(message = "模型编码不能为空")
    @Size(max = 100, message = "模型编码不能超过 100 字")
    private String modelCode;

    /** 厂商：dashscope / ollama / deepseek / openai … */
    @NotBlank(message = "厂商不能为空")
    @Size(max = 50, message = "厂商不能超过 50 字")
    private String provider;

    /** 类型：1 对话 2 向量 3 重排 */
    @NotNull(message = "模型类型不能为空")
    @Min(value = 1, message = "模型类型只能是 1 对话 / 2 向量 / 3 重排")
    @Max(value = 3, message = "模型类型只能是 1 对话 / 2 向量 / 3 重排")
    private Integer modelType;

    /** 接口地址；留空走各家默认地址 */
    @Size(max = 255, message = "接口地址不能超过 255 字")
    private String baseUrl;

    /** 明文 Key：新增必填，修改留空表示不修改 */
    @Size(max = 300, message = "API Key 长度异常")
    private String apiKey;

    /** 向量维度，仅 type=2 有效 */
    @Min(value = 1, message = "向量维度必须大于 0")
    @Max(value = 8192, message = "向量维度不能超过 8192")
    private Integer dimension;

    /** 温度 */
    @DecimalMin(value = "0.00", message = "温度不能小于 0")
    @DecimalMax(value = "2.00", message = "温度不能大于 2")
    private BigDecimal temperature;

    /** 核采样阈值 */
    @DecimalMin(value = "0.00", message = "topP 不能小于 0")
    @DecimalMax(value = "1.00", message = "topP 不能大于 1")
    private BigDecimal topP;

    /** 最大输出 token */
    @Min(value = 1, message = "最大输出 token 必须大于 0")
    @Max(value = 32768, message = "最大输出 token 不能超过 32768")
    private Integer maxTokens;

    /** 是否同类型默认：0 否 1 是 */
    private Integer isDefault;

    /** 状态：0 启用 1 停用 */
    private Integer status;

    /** 备注 */
    @Size(max = 500, message = "备注不能超过 500 字")
    private String remark;
}
