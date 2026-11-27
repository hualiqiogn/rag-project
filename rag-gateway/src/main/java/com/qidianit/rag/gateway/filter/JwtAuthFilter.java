package com.qidianit.rag.gateway.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qidianit.rag.common.jwt.JwtTemplate;
import com.qidianit.rag.common.result.R;
import io.jsonwebtoken.Claims;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * JWT 全局过滤器：白名单放行 -> 验签 -> 用户身份透传给下游
 *
 * @author 戴着假发的程序员
 */
@Component
public class JwtAuthFilter implements GlobalFilter, Ordered {

    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_USERNAME = "X-Username";
    public static final String HEADER_ROLES = "X-Roles";

    /**
     * 白名单从配置读取（Nacos: rag.security.whitelist），改完刷新即生效，不用改代码
     *
     * <p>默认值必须包含 /api/auth/refresh：access token 过期后浏览器已无有效凭证，
     * 刷新请求不可能带 Authorization 通过网关，只能走白名单。
     * 若 Nacos 单独配了 rag.security.whitelist，请同步把该路径加进去。
     */
    private final List<String> whiteList;

    private final JwtTemplate jwtTemplate;
    private final ObjectMapper objectMapper;

    public JwtAuthFilter(JwtTemplate jwtTemplate, ObjectMapper objectMapper,
                         @Value("${rag.security.whitelist:/api/auth/login,/api/auth/register,/api/auth/captcha,/api/auth/refresh}")
                         List<String> whiteList) {
        this.jwtTemplate = jwtTemplate;
        this.objectMapper = objectMapper;
        this.whiteList = whiteList;
    }

    /** 白名单路径匹配器：支持 ? * ** 通配，但不再用 startsWith 前缀匹配 */
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // 1. 无条件剥离客户端传入的信任头，白名单分支也不能例外。
        //    这些头只能由本过滤器验签后注入；不剥离的话，请求白名单接口时
        //    伪造的 X-User-Id 会原样透传到下游，下游信任它就会认错人。
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(HEADER_USER_ID);
                    headers.remove(HEADER_USERNAME);
                    headers.remove(HEADER_ROLES);
                })
                .build();
        ServerWebExchange cleaned = exchange.mutate().request(request).build();
        String path = request.getURI().getPath();

        // 2. 白名单：Ant 精确/通配匹配，去掉 startsWith。
        //    startsWith 会把 /api/auth/dicts/items 这类管理接口当成
        //    /api/auth/dicts 的子路径放行，是"配一条白名单开一片口子"。
        if (whiteList.stream().anyMatch(pattern -> pathMatcher.match(pattern, path))) {
            return chain.filter(cleaned);
        }

        // 3. 取 Token
        String auth = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (auth == null || !auth.startsWith("Bearer ")) {
            return unauthorized(exchange, "未登录或令牌缺失");
        }

        // 4. 验签解析
        Claims claims;
        try {
            claims = jwtTemplate.parse(auth.substring(7));
        } catch (Exception e) {
            return unauthorized(exchange, "令牌无效或已过期");
        }

        // 4.1 刷新令牌不能当访问令牌用：它有效期长得多，放行等于把短 token 的优势抹掉。
        //     老 token 没有 type 字段（升级前的存量），兼容放行，重新登录后自然带上 type。
        String tokenType = claims.get("type", String.class);
        if (JwtTemplate.TYPE_REFRESH.equals(tokenType)) {
            return unauthorized(exchange, "刷新令牌不能访问业务接口");
        }

        // 5. 身份透传给下游服务（基于已清洗的请求，只写验签出来的身份）
        ServerHttpRequest mutated = request.mutate()
                .header(HEADER_USER_ID, claims.getSubject())
                .header(HEADER_USERNAME, String.valueOf(claims.get("username")))
                .header(HEADER_ROLES, String.valueOf(claims.get("roles")))
                .build();
        return chain.filter(exchange.mutate().request(mutated).build());
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange, String msg) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(R.fail(401, msg));
        } catch (Exception e) {
            bytes = "{\"code\":401,\"msg\":\"unauthorized\",\"data\":null}".getBytes(StandardCharsets.UTF_8);
        }
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
