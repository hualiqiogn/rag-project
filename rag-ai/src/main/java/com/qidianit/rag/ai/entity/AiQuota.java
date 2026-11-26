package com.qidianit.rag.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * AI 用量配额（表 {@code ai_quota}）：一个用户一行，落库侧账本
 *
 * <p>高频计数在 Redis（{@code quota:used:{userId}:{yyyyMMdd}}），
 * 本表在每次记账时同步累加——Redis 挂了账本还在，
 * 从账本恢复计数即可，两边任一先挂都不丢账。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("ai_quota")
public class AiQuota {

    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 用户 ID（唯一） */
    private Long userId;

    /** 每日 token 上限（跨天自然重新生效） */
    private Long dailyLimit;

    /** 当日已用 token（跨天自动归零） */
    private Long dailyUsed;

    /** 计数归属日期：UPDATE 时按它判断是累加还是重置 */
    private LocalDate quotaDate;

    /** 累计已用 token（永不归零，报表口径） */
    private Long totalUsed;

    /** 状态：1 启用 0 停用（停用即禁止调用） */
    private Integer status;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;
}
