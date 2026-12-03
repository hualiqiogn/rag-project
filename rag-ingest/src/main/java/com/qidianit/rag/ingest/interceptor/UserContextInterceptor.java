package com.qidianit.rag.ingest.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Arrays;
import java.util.Set;

/**
 * 从网关透传的请求头中读取用户身份，放入 ThreadLocal
 *
 * <p>网关校验 JWT 后写 {@code X-User-Id} / {@code X-Username} / {@code X-Roles}
 * 三个头，这里只做搬运不做校验——"谁签发的谁校验"，业务服务重复验签
 * 等于把密钥又存了一份。角色头给知识库成员授权的 ADMIN 兜底判断用。
 *
 * @author 戴着假发的程序员
 */
@Component
public class UserContextInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(UserContextInterceptor.class);

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String userId = request.getHeader("X-User-Id");
        if (userId != null && !userId.isBlank()) {
            try {
                UserContext.set(Long.valueOf(userId), request.getHeader("X-Username"),
                        parseRoles(request.getHeader("X-Roles")));
            } catch (NumberFormatException e) {
                // 头被伪造或网关换了编码：不抛异常打断请求，当作匿名处理，
                // 需要的接口会在 Service 层以 401 拒绝
                log.warn("非法的 X-User-Id 请求头：{}", userId);
            }
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        // 必须清理：Tomcat 线程是复用的，不清理会把上一个请求的用户带给下一个
        UserContext.clear();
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
                .collect(java.util.stream.Collectors.toSet());
    }
}
