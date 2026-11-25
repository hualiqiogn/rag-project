package com.qidianit.rag.ai.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 审核结果：答案 + 判定，一个对象装完
 *
 * <p>调用方拿到后只需要做两件事：{@code answer = r.getAnswer()}（重写过就是新答案）
 * 和 {@code r.isPass()}。判断"用的是哪版答案"的复杂度全部收在这里，
 * 不让每个调用点自己比对字符串。
 *
 * @author 戴着假发的程序员
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuditResult {

    /** 当前版本的答案：没重写就是原答案，重写了就是新答案 */
    private String answer;

    /** true = 放行 */
    private boolean pass;

    /** 判定：grounded / partially / hallucination */
    private String verdict;

    /** 没通过的原因（给重写 Prompt 和前端用） */
    private String problem;

    /** 是否动过答案（重写过就是 true，救没救回来看 pass） */
    private boolean fixed;

    /**
     * 一次过审
     *
     * @param answer 原答案
     * @return 通过结果
     */
    public static AuditResult ok(String answer) {
        return new AuditResult(answer, true, "grounded", null, false);
    }

    /**
     * 拦下
     *
     * @param answer   触发审核的答案
     * @param problem  没通过的原因
     * @param verdict  判定：partially / hallucination
     * @return 不通过结果
     */
    public static AuditResult fail(String answer, String problem, String verdict) {
        return new AuditResult(answer, false, verdict, problem, false);
    }
}
