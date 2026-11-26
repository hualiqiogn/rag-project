package com.qidianit.rag.auth.enums;

/**
 * 操作日志的业务动作类型（列 {@code sys_oper_log.business_type} 的取值）
 *
 * <p>取值与建表注释对齐：0 其它 / 1 新增 / 2 修改 / 3 删除 / 4 查询 / 5 导出。
 * 查询为什么不记：查询量大、审计价值低，默认不埋 {@code @OperLog}——
 * 真要查"谁看过什么"，靠前端埋点更划算。
 *
 * @author 戴着假发的程序员
 */
public enum OperTypeEnum {

    /** 其它（默认值） */
    OTHER(0, "其它"),

    /** 新增 */
    INSERT(1, "新增"),

    /** 修改 */
    UPDATE(2, "修改"),

    /** 删除 */
    DELETE(3, "删除"),

    /** 查询 */
    SELECT(4, "查询"),

    /** 导出 */
    EXPORT(5, "导出");

    /** 存库值 */
    private final int code;

    /** 展示名 */
    private final String desc;

    OperTypeEnum(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public int getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }
}
