package com.qidianit.rag.ai.service.impl;

import com.qidianit.rag.ai.entity.AiQuota;
import com.qidianit.rag.ai.mapper.AiQuotaMapper;
import com.qidianit.rag.ai.service.QuotaService;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 配额服务实现：Redis 计数、账本兜底
 *
 * <p>两边分工：<b>Redis 管"现在用了多少"（每次 INCRBY，高频读写）</b>，
 * <b>ai_quota 表管"账目对不对"（每次记账同步 upsert，恢复用）</b>。
 * Redis 挂了就退化为"每次查库读账本"——慢一点但功能不丢，
 * 这也是降级：不是重试，是换一条更慢但可用的路。
 *
 * @author 戴着假发的程序员
 */
@Service
public class QuotaServiceImpl implements QuotaService {

    private static final Logger log = LoggerFactory.getLogger(QuotaServiceImpl.class);

    /** Redis 计数键前缀，完整键 quota:used:{userId}:{yyyy-MM-dd}（LocalDate ISO 格式），跨天天然分键 */
    private static final String KEY_PREFIX = "quota:used:";

    /** 状态：停用 */
    private static final int STATUS_DISABLED = 0;

    /** 默认日限额（与 ai_quota.daily_limit 列默认值一致，无配额行时兜底） */
    private static final long DEFAULT_DAILY_LIMIT = 100000L;

    private final AiQuotaMapper quotaMapper;

    private final StringRedisTemplate redis;

    public QuotaServiceImpl(AiQuotaMapper quotaMapper, StringRedisTemplate redis) {
        this.quotaMapper = quotaMapper;
        this.redis = redis;
    }

    /**
     * 配额检查
     *
     * @param userId 用户 ID
     */
    @Override
    public void checkQuota(Long userId) {
        AiQuota quota = quotaMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AiQuota>()
                        .eq(AiQuota::getUserId, userId));
        if (quota != null && quota.getStatus() != null && quota.getStatus() == STATUS_DISABLED) {
            throw new BizException(403, "账号 AI 调用已被停用，请联系管理员");
        }
        long limit = quota == null || quota.getDailyLimit() == null ? DEFAULT_DAILY_LIMIT : quota.getDailyLimit();

        long used = readUsed(userId, quota);
        if (used >= limit) {
            throw new BizException(429, "今日 AI 额度已用完（" + limit + " tokens），明天自动恢复，"
                    + "或联系管理员调整额度");
        }
    }

    /**
     * 记账累加
     *
     * @param userId 用户 ID
     * @param tokens 本次消耗
     */
    @Override
    public void charge(Long userId, int tokens) {
        if (userId == null || tokens <= 0) {
            return;
        }
        try {
            quotaMapper.charge(userId, tokens);
        } catch (Exception e) {
            // 账本写失败只告警：Redis 里还有一份计数，两边对账时能发现
            log.warn("配额账本累加失败：userId={} tokens={}", userId, tokens, e);
        }
        try {
            redis.opsForValue().increment(usedKey(userId), tokens);
        } catch (Exception e) {
            // Redis 挂了账本还有：下次 check 时 readUsed 会回退读库
            log.warn("配额 Redis 计数失败：userId={} tokens={}", userId, tokens, e);
        }
    }

    /**
     * 读当前用量：Redis 优先，miss 或异常时回退账本
     *
     * <p>回退读库用的是行上的 daily_used——如果行还是昨天的日期，
     * 说明今天还没消费过，直接按 0 算。
     *
     * @param userId 用户 ID
     * @param quota  账本行，可为 null（无记录 = 今天没用过）
     * @return 当前已用 token
     */
    private long readUsed(Long userId, AiQuota quota) {
        String key = usedKey(userId);
        try {
            String value = redis.opsForValue().get(key);
            if (value != null) {
                return Long.parseLong(value);
            }
        } catch (Exception e) {
            log.warn("配额 Redis 读取失败，回退账本：userId={}", userId, e);
        }
        long fromDb = 0;
        if (quota != null && LocalDate.now().equals(quota.getQuotaDate()) && quota.getDailyUsed() != null) {
            fromDb = quota.getDailyUsed();
        }
        try {
            // 回写 Redis：让后续检查走回高速路径；TTL 设到今天 23:59:59，跨天键自然过期
            redis.opsForValue().set(key, String.valueOf(fromDb), Duration.between(
                    LocalTime.now(), LocalTime.of(23, 59, 59)));
        } catch (Exception ignore) {
            // Redis 不可用时静默：readUsed 每次都会回退账本，功能不丢
        }
        return fromDb;
    }

    /**
     * Redis 计数键
     *
     * @param userId 用户 ID
     * @return 键名
     */
    private String usedKey(Long userId) {
        return KEY_PREFIX + userId + ":" + LocalDate.now();
    }

    /**
     * 默认日限额的兜底已抽为 {@link #DEFAULT_DAILY_LIMIT}，此方法删除
     */
}
