package com.qidianit.rag.ai.vo;

import lombok.Data;

/**
 * 模型用量统计（按模型聚合 ai_call_log）
 *
 * <p>与 {@link TopModelVO} 的区别：那个是"取前 N 名给大屏卡片"，
 * 这个是"完整清单给管理页表格"，带失败数和平均耗时，能看出哪个模型又慢又爱挂。
 *
 * @author 戴着假发的程序员
 */
@Data
public class ModelStatsVO {

    /** 模型调用编码；ai_call_log 允许 model_code 为 null，此时归入"未记录" */
    private String modelCode;

    /** 调用次数 */
    private Long calls;

    /** 失败次数 */
    private Long failCalls;

    /** token 合计 */
    private Long tokens;

    /** 平均耗时（毫秒） */
    private Long avgCostMillis;
}
