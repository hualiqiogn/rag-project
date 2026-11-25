package com.qidianit.rag.ai.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 检索结果 + 过程描述的组合返回
 *
 * <p>【为什么单独建一个类】检索的"结果"和"过程"要一起交给问答层：
 * 流式版把 trace 塞进 done 事件给前端展示，同步版只要 refs。
 * 给 search 加 trace 参数会让老调用方连坐改签名——组合返回，两套互不影响。
 *
 * @author 戴着假发的程序员
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RetrievalResult {

    /** 融合（+重排）后的最终引用列表 */
    private List<RetrievalChunkVO> refs;

    /** 检索过程描述；降级到第 3 级时 subQueries 是原句、routeHits 为空是正常的 */
    private RetrievalTraceVO trace;

    /**
     * 快捷工厂
     *
     * @param refs  引用列表
     * @param trace 过程描述，可空
     * @return 组合结果
     */
    public static RetrievalResult of(List<RetrievalChunkVO> refs, RetrievalTraceVO trace) {
        return new RetrievalResult(refs, trace);
    }
}
