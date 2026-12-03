package com.qidianit.rag.ingest.interceptor;

/**
 * 当前登录用户上下文（ThreadLocal）
 *
 * <p>身份由网关解析 JWT 后通过请求头透传，业务服务不再解析 Token——
 * "谁签发的谁校验"这条边界要守住，否则每个服务都得存一份密钥。
 *
 * <p>角色集合随身份一起透传（网关写 X-Roles 头）：知识库成员授权要区分
 * "库的创建者"和"后台管理员"，没有角色就没有 ADMIN 兜底判断的依据。
 * 与 rag-ai 的同名类保持同一口径，两个服务不共享代码是有意的——
 * 拆成公共模块后，改一处就得两个服务一起重新发布，反而失去独立部署的意义。
 *
 * @author 戴着假发的程序员
 */
public final class UserContext {

    /** 后台管理员角色标识，与 auth 侧 SysRole.roleKey / 前端 isAdmin 同口径 */
    public static final String ROLE_ADMIN = "ADMIN";

    private static final ThreadLocal<Long> USER_ID = new ThreadLocal<>();
    private static final ThreadLocal<String> USERNAME = new ThreadLocal<>();
    private static final ThreadLocal<java.util.Set<String>> ROLES = new ThreadLocal<>();

    private UserContext() {
    }

    /**
     * 写入当前请求的用户身份
     *
     * @param userId   用户主键
     * @param username 登录名
     */
    public static void set(Long userId, String username) {
        set(userId, username, java.util.Set.of());
    }

    /**
     * 写入当前请求的用户身份与角色
     *
     * @param userId   用户主键
     * @param username 登录名
     * @param roles    角色标识集合，如 ADMIN / USER
     */
    public static void set(Long userId, String username, java.util.Set<String> roles) {
        USER_ID.set(userId);
        USERNAME.set(username);
        ROLES.set(roles == null ? java.util.Set.of() : roles);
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
     * 判断当前用户是否后台管理员
     *
     * <p>知识库的写操作用它做服务端兜底：管理员不受成员授权限制。
     *
     * @return 角色集合含 ADMIN 时为 true
     */
    public static boolean isAdmin() {
        java.util.Set<String> roles = ROLES.get();
        return roles != null && roles.contains(ROLE_ADMIN);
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
        ROLES.remove();
    }
}
