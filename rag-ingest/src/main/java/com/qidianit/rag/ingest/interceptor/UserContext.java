package com.qidianit.rag.ingest.interceptor;

/**
 * 当前登录用户上下文（ThreadLocal）
 *
 * <p>身份由网关解析 JWT 后通过请求头透传，业务服务不再解析 Token——
 * "谁签发的谁校验"这条边界要守住，否则每个服务都得存一份密钥。
 *
 * @author 戴着假发的程序员
 */
public final class UserContext {

    private static final ThreadLocal<Long> USER_ID = new ThreadLocal<>();
    private static final ThreadLocal<String> USERNAME = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(Long userId, String username) {
        USER_ID.set(userId);
        USERNAME.set(username);
    }

    public static Long getUserId() {
        return USER_ID.get();
    }

    public static String getUsername() {
        return USERNAME.get();
    }

    public static void clear() {
        USER_ID.remove();
        USERNAME.remove();
    }
}
