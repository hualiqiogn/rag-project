package com.qidianit.rag.ai.enums;

/**
 * 模型调用结果（对应 ai_call_log.call_status）
 *
 * <p>不用 0/1 直接散在代码里：写库、查询条件、报表口径三处都用到这个值，
 * 任何一处手滑写错都不会报错，只会让统计悄悄少一半数据。
 *
 * @author 戴着假发的程序员
 */
public enum AiCallStatusEnum {

    /** 调用成功 */
    SUCCESS(0, "成功"),

    /** 调用失败（超时、限流、鉴权失败、返回体不完整都算） */
    FAILED(1, "失败");

    private final Integer code;

    private final String desc;

    AiCallStatusEnum(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    /**
     * 取状态码（落库值）
     *
     * @return 0 成功 / 1 失败
     */
    public Integer getCode() {
        return code;
    }

    /**
     * 取状态说明
     *
     * @return 状态说明
     */
    public String getDesc() {
        return desc;
    }
}
