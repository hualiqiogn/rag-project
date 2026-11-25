package com.qidianit.rag.common.exception;

/**
 * 业务异常
 *
 * @author 戴着假发的程序员
 */
public class BizException extends RuntimeException {

    private final Integer code;

    public BizException(String msg) {
        this(500, msg);
    }

    public BizException(Integer code, String msg) {
        super(msg);
        this.code = code;
    }

    public Integer getCode() {
        return code;
    }
}
