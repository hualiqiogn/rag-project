package com.qidianit.rag.ai.dto;

import com.qidianit.rag.ai.enums.AiCallSceneEnum;
import com.qidianit.rag.ai.enums.AiCallStatusEnum;
import lombok.Data;

/**
 * 模型调用记账入参
 *
 * <p>不直接用 {@code AiCallLog} 实体传参：实体是表的镜像，包含 id、create_time
 * 这些调用方根本不该管的列，而且以后表加字段，所有调用点都得跟着改。
 * DTO 只留"调用方真的知道"的东西。
 *
 * <p>trace_id 与 userId 不在 DTO 里：前者从 {@code AiTrace} 取、后者从
 * {@code UserContext} 取，都由记录服务统一填充，调用方不需要（也不该）关心。
 *
 * @author 戴着假发的程序员
 */
@Data
public class AiCallLogDTO {

    /** 所属会话；后台任务、链路外调用可为 null */
    private String sessionId;

    /** 用户 ID；不传则由记录服务从当前请求上下文补齐 */
    private Long userId;

    /** 场景：chat / embedding */
    private AiCallSceneEnum scene;

    /** 本次实际调用的模型名 */
    private String modelCode;

    /** 输入 token；embedding 场景为估算值 */
    private Integer promptTokens;

    /** 输出 token；embedding 场景恒为 0 */
    private Integer completionTokens;

    /** 合计 token；不传则由记录服务按输入 + 输出补齐 */
    private Integer totalTokens;

    /** 耗时（毫秒） */
    private Long costTime;

    /** 调用结果；不传按成功处理 */
    private AiCallStatusEnum status;

    /** 失败原因；记录服务会截断到 500 字符再入库 */
    private String errorMsg;
}
