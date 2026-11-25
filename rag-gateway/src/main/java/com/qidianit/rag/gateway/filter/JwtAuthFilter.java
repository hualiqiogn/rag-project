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
     * 默认值兜底，保证没导入配置时也能登录
     */
    private final List<String> whiteList;

    private final JwtTemplate jwtTemplate;
    private final ObjectMapper objectMapper;

    public JwtAuthFilter(JwtTemplate jwtTemplate, ObjectMapper objectMapper,
                         @Value("${rag.security.whitelist:/api/auth/login,/api/auth/register,/api/auth/captcha}")
                         List<String> whiteList) {
        this.jwtTemplate = jwtTemplate;
        this.objectMapper = objectMapper;
        this.whiteList = whiteList;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();

        // 1. 白名单直接放行
        if (whiteList.stream().anyMatch(path::startsWith)) {
            return chain.filter(exchange);
        }

        // 2. 取 Token
        String auth = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (auth == null || !auth.startsWith("Bearer ")) {
            return unauthorized(exchange, "未登录或令牌缺失");
        }

        // 3. 验签解析
        Claims claims;
        try {
            claims = jwtTemplate.parse(auth.substring(7));
        } catch (Exception e) {
            return unauthorized(exchange, "令牌无效或已过期");
        }

        // 4. 身份透传给下游服务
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
