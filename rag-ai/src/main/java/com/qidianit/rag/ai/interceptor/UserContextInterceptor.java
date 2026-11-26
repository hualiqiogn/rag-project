package com.qidianit.rag.ai.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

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
            UserContext.set(Long.valueOf(userId), request.getHeader("X-Username"),
                    parseRoles(request.getHeader("X-Roles")));
        } catch (NumberFormatException e) {
            // 头被伪造或网关换了编码：不抛异常打断请求，当作匿名处理，
            // 需要的接口会在 Service 层以 401 拒绝
            log.warn("非法的 X-User-Id 请求头：{}", userId);
        }
        return true;
    }

    /**
     * 解析网关注入的角色头
     *
     * <p>网关用 {@code String.valueOf(claims.get("roles"))} 写头，JWT 里 roles 是
     * List，所以拿到的是 {@code [ADMIN, USER]} 这种带方括号的形式；去掉首尾括号
     * 再按逗号切。解析失败就当无角色，管理端接口会据此拒绝，不会误放行。
     *
     * @param header X-Roles 头，可空
     * @return 角色标识集合；空头返回空集合
     */
    private Set<String> parseRoles(String header) {
        if (header == null || header.isBlank()) {
            return Set.of();
        }
        String text = header.trim();
        if (text.startsWith("[") && text.endsWith("]")) {
            text = text.substring(1, text.length() - 1);
        }
        if (text.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(text.split(","))
                .map(String::trim)
                .filter(role -> !role.isEmpty())
                .collect(Collectors.toSet());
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
