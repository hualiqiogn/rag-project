package com.qidianit.rag.ai.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 问答入参
 *
 * <p>沿用本项目 Web 入参的 {@code XxxRequest} 命名（与 ingest 的 40+ 个入参保持一致），
 * 不叫 ChatDTO——同一个项目里两套叫法只会让后来的人多查一次。
 *
 * @author 戴着假发的程序员
 */
@Data
public class ChatRequest {

    /** 会话业务 ID（UUID），必传：不传就没法把消息挂到某个会话下 */
    private String sessionId;

    /**
     * 用户提问原文，长度上限 2000
     *
     * <p>没有上限的话，一次几十 MB 的提问就能把 Prompt 撑爆——
     * 模型端直接报错是小事，embedding 那一步的账单先爆炸。
     * 失败文案由全局异常处理器从注解 message 里取，前端直接可读。
     */
    @Size(max = 2000, message = "提问内容过长，请控制在 2000 字以内")
    private String question;

    /**
     * 知识库 ID
     *
     * <p>为 null 表示"全部知识库"——不按库过滤，在全部启用的库里召回。
     * 这是前端下拉的默认项，不是"忘了传"。
     */
    private Long kbId;

    /**
     * 用户指定的对话模型 ID
     *
     * <p>为 null 表示按场景配置走默认（降级链的第一个）。
     * 传了也**不是"只准用它"**：网关会把它排到降级链首位，
     * 它调不通时后面配置的备用模型照样顶上来——
     * 用户选模型是偏好，不是"要么成功要么失败"的硬约束。
     */
    private Long modelId;
}
