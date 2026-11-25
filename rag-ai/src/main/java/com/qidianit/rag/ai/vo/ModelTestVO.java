package com.qidianit.rag.ai.vo;

import lombok.Data;

/**
 * 模型连通性测试结果
 *
 * <p>不抛异常而是把失败原因放进 {@code message}：测试按钮的语义是
 * "告诉我通不通、不通为什么"，不是"让我看一个 500"。
 * 供应商返回的 401/404/超时原文比任何自定义文案都更有诊断价值，
 * 所以异常信息要原样带出来，不做美化。
 *
 * @author 戴着假发的程序员
 */
@Data
public class ModelTestVO {

    /** 是否连通 */
    private Boolean success;

    /** 实际调用的模型名 */
    private String modelCode;

    /** 耗时（毫秒），3~5 秒属正常，超过 10 秒说明地址或网络有问题 */
    private Long costMillis;

    /** 成功时是模型回复摘要，失败时是供应商返回的原因 */
    private String message;
}
