package com.qidianit.rag.ai.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 从网关透传的请求头中读取用户身份，放入 ThreadLocal
 *
 * <p>网关校验 JWT 通过后会写 {@code X-User-Id} / {@code X-Username} 两个头，
 * 下游服务只认这两个头，不再碰 Token 本身。
 *
 * @author 戴着假发的程序员
 */
@Component
public class UserContextInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(UserContextInterceptor.class);

    /**
     * 请求进入时写入用户上下文
     *
     * @param request  当前请求
     * @param response 当前响应
     * @param handler  命中的处理器
     * @return 恒为 true，身份缺失留给业务层判断（有些接口本就允许匿名）
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String userId = request.getHeader("X-User-Id");
        if (userId == null || userId.isBlank()) {
            return true;
        }
        try {
            UserContext.set(Long.valueOf(userId), request.getHeader("X-Username"));
        } catch (NumberFormatException e) {
            // 头被伪造或网关换了编码：不抛异常打断请求，当作匿名处理，
            // 需要的接口会在 Service 层以 401 拒绝
            log.warn("非法的 X-User-Id 请求头：{}", userId);
        }
        return true;
    }

    /**
     * 请求结束时清理上下文
     *
     * @param request  当前请求
     * @param response 当前响应
     * @param handler  命中的处理器
     * @param ex       处理过程中的异常
     */
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        UserContext.clear();
    }
}
