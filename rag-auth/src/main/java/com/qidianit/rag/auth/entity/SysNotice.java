package com.qidianit.rag.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 公告实体（对应 rag_auth.sys_notice）
 *
 * <p>两个"状态"字段语义不同，不要混：
 * <ul>
 *   <li>{@code status}：记录本身有效与否（0正常 1停用），全库统一约定；</li>
 *   <li>{@code publishStatus}：业务生命周期（0草稿 1已发布 2已下线）。</li>
 * </ul>
 * 合并成一个字段会丢失"这条公告是被撤下了，还是这条记录作废了"的区别。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("sys_notice")
public class SysNotice {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String noticeTitle;

    /** 1通知 2公告（取值建议来自字典 sys_notice_type） */
    private Integer noticeType;

    private String noticeContent;

    /** 0草稿 1已发布 2已下线 */
    private Integer publishStatus;

    /** 0否 1是：前台横幅优先取置顶 */
    private Integer isTop;

    /** 生效时间，null=立即生效 */
    private LocalDateTime startTime;

    /** 失效时间，null=永久有效 */
    private LocalDateTime endTime;

    /** 首次发布时间，重新发布不覆盖 */
    private LocalDateTime publishTime;

    private Long publisherId;

    private Integer viewCount;

    /** 0正常 1停用 */
    private Integer status;

    private String remark;

    private Integer deleted;

    private Long createBy;

    private LocalDateTime createTime;

    private Long updateBy;

    private LocalDateTime updateTime;
}
