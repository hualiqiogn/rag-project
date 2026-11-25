package com.qidianit.rag.ai.config;

import com.qidianit.rag.ai.interceptor.UserContextInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web 配置：注册用户上下文拦截器
 *
 * <p>作用范围 {@code /**}：会话与问答接口都依赖 {@code UserContext.getUserId()}，
 * 少拦一个路径就会出现"用户 id 为 null → 查不到会话"的怪现象。
 *
 * @author 戴着假发的程序员
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final UserContextInterceptor userContextInterceptor;

    public WebConfig(UserContextInterceptor userContextInterceptor) {
        this.userContextInterceptor = userContextInterceptor;
    }

    /**
     * 注册拦截器
     *
     * @param registry 拦截器注册表
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(userContextInterceptor).addPathPatterns("/**");
    }
}
