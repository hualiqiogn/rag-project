package com.qidianit.rag.ai.vo;

import lombok.Data;

/**
 * 模型调用排行（TOP N）
 *
 * @author 戴着假发的程序员
 */
@Data
public class TopModelVO {

    /** 模型编码，如 deepseek-chat */
    private String modelCode;

    /** 调用次数 */
    private Long calls;

    /** 累计 token */
    private Long tokens;
}
