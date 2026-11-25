package com.qidianit.rag.ai.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 消息反馈入参
 *
 * <p>rating 的取值校验（1/2）放在 Service 里做——@Min/@Max 只能拦范围，
 * 拦不住 3、7 这种"范围内的非法值"，两处各管一段。
 *
 * @author 戴着假发的程序员
 */
@Data
public class FeedbackRequest {

    /** 会话业务 ID（与 messageId 组成三重归属校验） */
    @NotNull(message = "会话 id 不能为空")
    private String sessionId;

    /** 被反馈的消息 ID */
    @NotNull(message = "消息 id 不能为空")
    private Long messageId;

    /** 评价：1 赞 2 踩 */
    @NotNull(message = "评价不能为空")
    @Min(value = 1, message = "评价只能是 1 赞或 2 踩")
    @Max(value = 2, message = "评价只能是 1 赞或 2 踩")
    private Integer rating;

    /** 踩的原因；点赞时忽略（服务端强制清空，避免历史原因污染赞的数据） */
    @Size(max = 200, message = "反馈原因不能超过 200 字")
    private String reason;
}
