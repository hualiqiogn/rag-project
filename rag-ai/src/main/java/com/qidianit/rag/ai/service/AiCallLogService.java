package com.qidianit.rag.ai.service;

import com.qidianit.rag.ai.dto.AiCallLogDTO;

/**
 * 模型调用记账服务
 *
 * <p><b>同步写入、内部吞异常</b>：记账是旁路动作，不能因为它失败就把一次问答搞挂。
 * 同步而不是异步，是因为这里写的是"钱"的数据——异步队列丢一条就是一笔账对不上，
 * 而一次 insert 只有毫秒级，还没到需要为它上消息队列的量级。
 *
 * @author 戴着假发的程序员
 */
public interface AiCallLogService {

    /**
     * 记录一次模型调用
     *
     * <p>trace_id、userId 由实现内部从上下文补齐；任何异常都不会抛给调用方。
     *
     * @param callLog 记账入参
     */
    void record(AiCallLogDTO callLog);
}
