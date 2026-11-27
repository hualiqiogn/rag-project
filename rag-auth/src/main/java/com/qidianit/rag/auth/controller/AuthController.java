package com.qidianit.rag.auth.controller;

import com.qidianit.rag.auth.dto.LoginRequest;
import com.qidianit.rag.auth.dto.RefreshTokenRequest;
import com.qidianit.rag.auth.dto.RegisterRequest;
import com.qidianit.rag.auth.service.AuthService;
import com.qidianit.rag.auth.service.UserService;
import com.qidianit.rag.auth.vo.LoginVO;
import com.qidianit.rag.auth.vo.UserVO;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.result.R;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口：登录、注册、当前用户、登出
 *
 * <p>用户管理的增删改查在 {@link UserController}，这里只放"进门"相关的四条：
 * <ul>
 *   <li>{@code POST /auth/login}    —— 白名单放行，不需要 Token；</li>
 *   <li>{@code POST /auth/register} —— 白名单放行，<b>前台用户自助注册的唯一入口</b>；</li>
 *   <li>{@code GET  /auth/me}       —— 前端刷新后恢复用户状态，需要 Token；</li>
 *   <li>{@code POST /auth/refresh}  —— 白名单放行，用 refresh token 换一对新令牌；</li>
 *   <li>{@code POST /auth/logout}   —— 教学版只返回成功（JWT 无状态，真注销要靠 Redis 黑名单）。</li>
 * </ul>
 *
 * <p><b>登录不分后台前台</b>：两类用户走同一个接口、同一套 BCrypt 校验、
 * 同一份失败锁定策略，差别只在返回的菜单树——后台用户的菜单树非空，
 * 前台用户的菜单树是空数组。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService authService;
    private final UserService userService;

    public AuthController(AuthService authService, UserService userService) {
        this.authService = authService;
        this.userService = userService;
    }

    @PostMapping("/login")
    public R<LoginVO> login(@RequestBody @Valid LoginRequest req, HttpServletRequest http) {
        return R.ok(authService.login(req, clientIp(http), http.getHeader("User-Agent")));
    }

    /**
     * 前台注册
     *
     * <p>这个接口在网关白名单里（{@code /api/auth/register}），<b>任何人都能调</b>，
     * 所以它涉及的每一个"决定能力"的字段都由服务端写死：
     * 类型 = 前台用户（2）、角色 = USER。请求体里根本没有这些字段。
     *
     * <p>注册成功不直接发 Token：让用户自己登录一次，顺便确认密码记对了没有。
     * 真实项目里这里还会接验证码/手机号校验，教学版从简。
     */
    @PostMapping("/register")
    public R<UserVO> register(@RequestBody @Valid RegisterRequest req) {
        return R.ok(userService.register(req));
    }

    /**
     * 当前用户信息
     *
     * <p>{@code X-User-Id} 由网关验签后写入。直接访问 8081（绕过网关）拿不到这个头，
     * 请求会被拒绝——这正是"内部信任头必须配合网络隔离"的原因。
     */
    @GetMapping("/me")
    public R<LoginVO> me(@RequestHeader(value = "X-User-Id", required = false) Long userId) {
        if (userId == null) {
            throw new BizException(401, "未登录或令牌缺失");
        }
        return R.ok(authService.currentUser(userId));
    }

    /**
     * 刷新令牌换新的访问令牌
     *
     * <p>access token 过期后前端静默调用，用户无感。刷新令牌带 type=refresh，
     * 网关天然拒绝它访问业务接口（"/auth/refresh" 在白名单里，不验签也能到）。
     */
    @PostMapping("/refresh")
    public R<LoginVO> refresh(@Valid @RequestBody RefreshTokenRequest req) {
        return R.ok(authService.refresh(req.getRefreshToken()));
    }

    @PostMapping("/logout")
    public R<Void> logout() {
        // 教学版：JWT 无状态，服务端没有会话可销毁，前端删掉 Token 即"登出"
        return R.ok();
    }

    /**
     * 取真实客户端 IP
     *
     * <p>经过网关后 {@code remoteAddr} 是网关的地址，必须从 {@code X-Forwarded-For}
     * 取第一段（最初的客户端）。这个头可以被伪造，所以只能用于日志，不能做安全判断。
     */
    private String clientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
