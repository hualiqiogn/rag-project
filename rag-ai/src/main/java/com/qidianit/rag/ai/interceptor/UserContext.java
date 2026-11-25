package com.qidianit.rag.ai.interceptor;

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

    /**
     * 写入当前请求的用户身份
     *
     * @param userId   用户主键
     * @param username 登录名
     */
    public static void set(Long userId, String username) {
        USER_ID.set(userId);
        USERNAME.set(username);
    }

    /**
     * 取当前请求的用户主键
     *
     * @return 用户主键；未登录时为 null
     */
    public static Long getUserId() {
        return USER_ID.get();
    }

    /**
     * 取当前请求的登录名
     *
     * @return 登录名；未登录时为 null
     */
    public static String getUsername() {
        return USERNAME.get();
    }

    /**
     * 清理上下文
     *
     * <p>Tomcat 线程是复用的，不清理会把上一个请求的用户带给下一个请求——
     * 这是最隐蔽的越权漏洞之一，必须在请求结束时无条件清掉。
     */
    public static void clear() {
        USER_ID.remove();
        USERNAME.remove();
    }
}
