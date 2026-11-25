package com.qidianit.rag.auth.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 公告展示对象
 *
 * <p>{@code publisherName} 来自 left join sys_user：公告列表要显示"谁发的"。
 * 用 left join 而不是内连接——发布人账号被删后公告本身仍然要能看，
 * 内连接会让这类历史公告整行消失。
 *
 * @author 戴着假发的程序员
 */
@Data
public class NoticeVO {

    private Long id;

    private String noticeTitle;

    private Integer noticeType;

    private String noticeContent;

    /** 0草稿 1已发布 2已下线 */
    private Integer publishStatus;

    private Integer isTop;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime publishTime;

    private Long publisherId;

    private String publisherName;

    private Integer viewCount;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
