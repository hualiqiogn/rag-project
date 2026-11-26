package com.qidianit.rag.ai.service;

/**
 * 用量配额服务：拦在问答入口，账挂在模型记账上
 *
 * <p>两件事：
 * <ul>
 *   <li><b>check</b>——问答入口查"今天还剩多少额度"，超了直接 429，
 *       不让用户带着必失败的请求跑完整条检索流水线再失败；</li>
 *   <li><b>charge</b>——每次模型调用记账时把 token 累加进去。
 *       挂在 {@code AiCallLogService.record} 上而不是各业务方法里：
 *       记账是所有模型调用的必经点，漏不掉；聊天、改写、向量化、精排
 *       都是真实成本，全部计入。</li>
 * </ul>
 *
 * @author 戴着假发的程序员
 */
public interface QuotaService {

    /**
     * 配额检查：超过当日上限抛 {@code BizException(429)}
     *
     * <p>检查在"本次请求开始前"做——单次回答可能很大，扣费在事后，
     * 所以限制的是"下一问"，这是所有按量计费系统的通用语义。
     *
     * @param userId 用户 ID
     */
    void checkQuota(Long userId);

    /**
     * 记账累加：Redis 高频计数 + 账本落库
     *
     * <p>任何异常都吞掉并告警——计费挂了把用户的问答搞挂，
     * 是典型的旁路打崩主路；宁可少记一笔，不能拒一次答。
     *
     * @param userId 用户 ID
     * @param tokens 本次消耗 token 数
     */
    void charge(Long userId, int tokens);
}
