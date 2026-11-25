package com.qidianit.rag.ai.support;

import java.util.UUID;

/**
 * 链路 ID 上下文（ThreadLocal）
 *
 * <p>一次提问可能调 2~4 次模型（向量化、生成、改写、审核），它们各自落一行
 * {@code ai_call_log}。要回答"这次提问到底花了多少"，就需要一个把它们串起来的键——
 * 这个键就是 trace_id：进入问答入口时生成一次，整条链路上所有记账都读它。
 *
 * <p><b>为什么放 ThreadLocal 而不是一路传参</b>：记账是横切关注点，
 * 为了传一个 ID 去改 {@code RetrievalService}、{@code PromptBuilder} 的方法签名，
 * 会让业务代码到处带着一个与业务无关的参数。放 ThreadLocal 后，
 * 谁需要谁自己取，方法签名保持干净。
 *
 * <p><b>必须成对使用</b>：{@link #start()} 之后一定要在 finally 里 {@link #clear()}。
 * Tomcat 线程是复用的，不清就会把上一次请求的 trace_id 带给下一个请求——
 * 表现是两笔无关的提问被算成同一条链路，成本报表直接错。
 *
 * @author 戴着假发的程序员
 */
public final class AiTrace {

    private static final ThreadLocal<String> TRACE_ID = new ThreadLocal<>();

    private AiTrace() {
    }

    /**
     * 开启一条链路，生成并绑定新的 trace_id
     *
     * <p>用 UUID 去掉中划线：32 位十六进制，比带中划线的 36 位省 4 个字节，
     * 而且不含特殊字符，塞进日志、URL、JSON 都不用转义。
     *
     * @return 本次链路的 trace_id
     */
    public static String start() {
        String traceId = UUID.randomUUID().toString().replace("-", "");
        TRACE_ID.set(traceId);
        return traceId;
    }

    /**
     * 取当前链路的 trace_id
     *
     * @return trace_id；不在链路内（如定时任务、直连调用）时为 null
     */
    public static String getTraceId() {
        return TRACE_ID.get();
    }

    /**
     * 清理当前线程的 trace_id
     *
     * <p>必须在 finally 里调用，理由见类注释。
     */
    public static void clear() {
        TRACE_ID.remove();
    }
}
