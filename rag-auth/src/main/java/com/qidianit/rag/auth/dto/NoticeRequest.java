package com.qidianit.rag.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 公告新增 / 修改请求
 *
 * <p><b>请求体里没有 publishStatus</b>：发布状态只能通过
 * {@code PUT /auth/notices/{id}/status} 这个专门接口改。
 * 让它出现在编辑表单里，等于允许"改个标题顺手把草稿发出去"，
 * 一旦误操作就是全站可见——<b>状态的流转要独立成动作，不要混进内容编辑</b>。
 *
 * @author 戴着假发的程序员
 */
@Data
public class NoticeRequest {

    @NotBlank(message = "公告标题不能为空")
    @Size(max = 100, message = "公告标题最长 100 字")
    private String noticeTitle;

    /** 1通知 2公告 */
    @NotNull(message = "公告类型不能为空")
    private Integer noticeType;

    @NotBlank(message = "公告内容不能为空")
    private String noticeContent;

    /** 0否 1是 */
    private Integer isTop;

    /** 生效时间，可空 = 立即生效 */
    private LocalDateTime startTime;

    /** 失效时间，可空 = 永久有效 */
    private LocalDateTime endTime;

    @Size(max = 500, message = "备注最长 500 字")
    private String remark;
}
