package com.qidianit.rag.ai.service.impl;

import com.qidianit.rag.ai.dto.AiCallLogDTO;
import com.qidianit.rag.ai.entity.AiCallLog;
import com.qidianit.rag.ai.enums.AiCallStatusEnum;
import com.qidianit.rag.ai.interceptor.UserContext;
import com.qidianit.rag.ai.mapper.AiCallLogMapper;
import com.qidianit.rag.ai.service.AiCallLogService;
import com.qidianit.rag.ai.service.QuotaService;
import com.qidianit.rag.ai.support.AiTrace;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 模型调用记账实现
 *
 * <p>三件事：补上下文（trace_id / userId）、补默认值（token 0、成功态）、
 * 兜住异常。业务代码里一行 {@code record(dto)} 就够，不用关心表结构。
 *
 * @author 戴着假发的程序员
 */
@Service
public class AiCallLogServiceImpl implements AiCallLogService {

    private static final Logger log = LoggerFactory.getLogger(AiCallLogServiceImpl.class);

    /** error_msg 列宽 500：超长会把整条 insert 带崩，入库前必须截断 */
    private static final int MAX_ERROR_LENGTH = 500;

    private final AiCallLogMapper aiCallLogMapper;
    private final QuotaService quotaService;

    public AiCallLogServiceImpl(AiCallLogMapper aiCallLogMapper, QuotaService quotaService) {
        this.aiCallLogMapper = aiCallLogMapper;
        this.quotaService = quotaService;
    }

    /**
     * 记录一次模型调用
     *
     * @param callLog 记账入参；为 null 或场景为空时直接忽略
     */
    @Override
    public void record(AiCallLogDTO callLog) {
        if (callLog == null || callLog.getScene() == null) {
            return;
        }
        try {
            int promptTokens = defaultZero(callLog.getPromptTokens());
            int completionTokens = defaultZero(callLog.getCompletionTokens());

            AiCallLog entity = new AiCallLog();
            // 链路 ID 从上下文取：调用方不需要知道当前是第几次调用，
            // 但报表要按 trace_id 把一次提问的几次调用加总
            entity.setTraceId(AiTrace.getTraceId());
            entity.setSessionId(callLog.getSessionId());
            entity.setUserId(callLog.getUserId() == null ? UserContext.getUserId() : callLog.getUserId());
            entity.setScene(callLog.getScene().getCode());
            entity.setModelCode(callLog.getModelCode());
            entity.setPromptTokens(promptTokens);
            entity.setCompletionTokens(completionTokens);
            entity.setTotalTokens(callLog.getTotalTokens() == null
                    ? promptTokens + completionTokens : callLog.getTotalTokens());
            entity.setCostTime(callLog.getCostTime() == null ? 0L : callLog.getCostTime());
            entity.setCallStatus(callLog.getStatus() == null
                    ? AiCallStatusEnum.SUCCESS.getCode() : callLog.getStatus().getCode());
            entity.setErrorMsg(truncate(callLog.getErrorMsg()));
            aiCallLogMapper.insert(entity);
            // 配额扣减挂在记账上：这里是一切模型调用的必经点，
            // 聊天/改写/向量化/精排都是真实成本，漏不掉（见 QuotaService 注释）
            quotaService.charge(entity.getUserId(), entity.getTotalTokens());
        } catch (Exception e) {
            // 记账失败不影响问答：这条日志丢了顶多报表少一行，
            // 要是把异常抛出去，用户看到的是一次"明明答出来了却报错"
            log.warn("模型调用日志落库失败，traceId={}，scene={}",
                    AiTrace.getTraceId(), callLog.getScene().getCode(), e);
        }
    }

    /**
     * 空值兜底为 0
     *
     * @param value 原值
     * @return 原值；为 null 时返回 0
     */
    private int defaultZero(Integer value) {
        return value == null ? 0 : value;
    }

    /**
     * 截断超长文本
     *
     * @param text 原始文本
     * @return 不超过 {@value #MAX_ERROR_LENGTH} 个字符的文本
     */
    private String truncate(String text) {
        if (text == null || text.length() <= MAX_ERROR_LENGTH) {
            return text;
        }
        return text.substring(0, MAX_ERROR_LENGTH);
    }
}
