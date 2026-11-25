package com.qidianit.rag.ai.vo;

import lombok.Data;

import java.util.List;

/**
 * 检索过程描述：一次检索流水线的轨迹，给前端与排查用
 *
 * <p>数据面为空但用户抱怨"查不到"时，先看这里：拆了几个子问题、
 * 降级到第几级、有没有走精排——三秒钟定位是策略问题还是数据问题。
 *
 * @author 戴着假发的程序员
 */
@Data
public class RetrievalTraceVO {

    /** 本轮实际使用的检索式（多路时为拆解出的子问题列表；单路时是整句） */
    private List<String> subQueries;

    /**
     * 降级级别：0 正常阈值命中 / 1 放宽阈值（×0.7）命中 /
     * 2 换回用户原句命中。没有召回时走不到精排，级别含义见检索实现
     */
    private Integer degradedLevel;

    /** 是否经过了 rerank 精排（false = rerank 未启用/失败/候选过少，按粗排顺序返回） */
    private boolean reranked;
}
