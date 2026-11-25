package com.qidianit.rag.common.exception;

import com.qidianit.rag.common.result.R;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 全局异常处理（各服务通过 scanBasePackages 扫到即可生效）
 *
 * @author 戴着假发的程序员
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BizException.class)
    public R<Void> handleBiz(BizException e) {
        return R.fail(e.getCode(), e.getMessage());
    }

    /**
     * 参数校验失败（@Valid 触发）
     *
     * <p>不处理的话会落到下面的兜底分支，前端拿到的就是
     * "系统繁忙，请稍后再试：Validation failed for argument..."——用户完全看不懂。
     * 这里取第一条字段错误信息返回，前端直接弹提示即可。
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public R<Void> handleValid(MethodArgumentNotValidException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String msg = fieldError == null ? "参数校验失败" : fieldError.getDefaultMessage();
        return R.fail(400, msg);
    }

    @ExceptionHandler(Exception.class)
    public R<Void> handleOther(Exception e) {
        return R.fail(500, "系统繁忙，请稍后再试：" + e.getMessage());
    }
}
