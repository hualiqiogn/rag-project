package com.qidianit.rag.auth.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 管理端接口的服务端角色守卫
 *
 * <p>前端路由 meta.perm 只控制菜单显隐，挡不住直接调 HTTP 接口的人。
 * 网关验签后把角色写进 {@code X-Roles} 头，这里据此做服务端兜底——
 * 普通用户即使拿到有效 Token，也调不了用户/角色/菜单/部门/日志等管理接口。
 *
 * <p>身份头只由网关注入；绕过网关直连 8081 时头为空，管理接口一律 403。
 *
 * @author 戴着假发的程序员
 */
@Component
public class AdminGuardInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(AdminGuardInterceptor.class);

    /** 后台管理员角色标识，与 auth 侧 SysRole.roleKey / JWT claims 同口径 */
    private static final String ROLE_ADMIN = "ADMIN";

    /**
     * 受保护的管理接口前缀：这些路径下的所有方法都要求 ADMIN。
     * 用户自己的资料修改走 /auth/me/**，不在此清单内。
     */
    private static final List<String> ADMIN_PREFIXES = List.of(
            "/auth/users", "/auth/roles", "/auth/menus", "/auth/depts",
            "/auth/dicts", "/auth/notices", "/auth/logs"
    );

    /**
     * 前缀命中但放行的精确路径：前台用户也需要读这些 GET。
     * 字典项给对话页做下拉，已发布公告给前台首页展示；写操作仍受 ADMIN 保护。
     */
    private static final Set<String> PUBLIC_GET_PATHS = Set.of(
            "/auth/dicts/items", "/auth/dicts/types", "/auth/notices/published"
    );

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String path = request.getRequestURI();
        String method = request.getMethod();

        // CORS 预检请求不带身份头，直接放行让框架处理
        if (HttpMethod.OPTIONS.matches(method)) {
            return true;
        }
        // 公开读接口：前台用户可见
        if (HttpMethod.GET.matches(method) && isPublicGet(path)) {
            return true;
        }
        if (!isAdminPath(path)) {
            return true;
        }
        if (hasAdminRole(request.getHeader("X-Roles"))) {
            return true;
        }

        log.warn("非管理员访问管理接口被拒绝：path={}，method={}，roles={}",
                path, method, request.getHeader("X-Roles"));
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"code\":403,\"msg\":\"需要管理员权限\",\"data\":null}");
        return false;
    }

    /**
     * 判断路径是否落在管理接口前缀下
     *
     * @param path 请求路径
     * @return 命中任一管理前缀时为 true
     */
    private boolean isAdminPath(String path) {
        String normalized = path.startsWith("/api") ? path.substring(4) : path;
        return ADMIN_PREFIXES.stream().anyMatch(prefix ->
                normalized.equals(prefix) || normalized.startsWith(prefix + "/"));
    }

    /**
     * 判断是否为放行的公开 GET
     *
     * @param path 请求路径
     * @return 精确命中公开路径时为 true
     */
    private boolean isPublicGet(String path) {
        String normalized = path.startsWith("/api") ? path.substring(4) : path;
        if (PUBLIC_GET_PATHS.contains(normalized)) {
            return true;
        }
        // 前台按字典类型取项：/auth/dicts/items/{dictType}
        return normalized.startsWith("/auth/dicts/items/");
    }

    /**
     * 解析网关注入的角色头并判断是否含 ADMIN
     *
     * <p>网关用 {@code String.valueOf(claims.get("roles"))} 写头，JWT 里 roles 是 List，
     * 拿到的是 {@code [ADMIN, USER]} 这种形式；去掉首尾方括号再按逗号切。
     *
     * @param header X-Roles 头，可空
     * @return 含 ADMIN 角色时为 true
     */
    private boolean hasAdminRole(String header) {
        if (header == null || header.isBlank()) {
            return false;
        }
        String text = header.trim();
        if (text.startsWith("[") && text.endsWith("]")) {
            text = text.substring(1, text.length() - 1);
        }
        return Arrays.stream(text.split(","))
                .map(String::trim)
                .anyMatch(ROLE_ADMIN::equals);
    }
}
