package com.qidianit.rag.common.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;

/**
 * JWT 签发与解析工具（HS256，密钥各服务共享，放 Nacos 配置）
 *
 * @author 戴着假发的程序员
 */
public class JwtTemplate {

    /** 访问令牌类型标记，网关注入身份头时据此拒绝 refresh token 冒充 */
    public static final String TYPE_ACCESS = "access";

    /** 刷新令牌类型标记：只能换 token，不能访问业务接口 */
    public static final String TYPE_REFRESH = "refresh";

    private final SecretKey key;
    private final long expireMillis;
    private final long refreshExpireMillis;

    public JwtTemplate(String secret, long expireMillis) {
        this(secret, expireMillis, expireMillis * 7);
    }

    public JwtTemplate(String secret, long expireMillis, long refreshExpireMillis) {
        // HS256 要求密钥至少 32 字节
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expireMillis = expireMillis;
        this.refreshExpireMillis = refreshExpireMillis;
    }

    /**
     * 签发访问令牌（带 type=access，有效期短）
     */
    public String create(Long userId, String username, List<String> roles) {
        return sign(userId, username, roles, expireMillis, TYPE_ACCESS);
    }

    /**
     * 签发刷新令牌（带 type=refresh，有效期长，只能用于 /auth/refresh）
     */
    public String createRefresh(Long userId, String username, List<String> roles) {
        return sign(userId, username, roles, refreshExpireMillis, TYPE_REFRESH);
    }

    /**
     * 解析并验签，失败抛 JwtException
     */
    public Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    /**
     * 解析刷新令牌：除验签外，必须确认 type=refresh。
     *
     * <p>不这么做的话，访问令牌也能拿来换令牌，refresh 的过期时间形同虚设。
     */
    public Claims parseRefresh(String token) {
        Claims claims = parse(token);
        if (!TYPE_REFRESH.equals(claims.get("type", String.class))) {
            throw new IllegalArgumentException("令牌类型不是 refresh");
        }
        return claims;
    }

    /**
     * 统一签发实现
     *
     * @param userId    用户主键
     * @param username  登录名
     * @param roles     角色标识
     * @param ttlMillis 有效期（毫秒）
     * @param type      access / refresh
     * @return JWT 字符串
     */
    private String sign(Long userId, String username, List<String> roles,
                        long ttlMillis, String type) {
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("roles", roles)
                .claim("type", type)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ttlMillis))
                .signWith(key)
                .compact();
    }
}
