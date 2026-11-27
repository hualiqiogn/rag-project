package com.qidianit.rag.auth.config;

import com.qidianit.rag.auth.interceptor.AdminGuardInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * auth 服务 Web 配置：注册管理端角色守卫
 *
 * <p>拦截所有路径，由 {@link AdminGuardInterceptor} 自己判断哪些是管理接口——
 * 这样新增管理接口时不用改配置，只要路径落在约定前缀下就自动受保护。
 *
 * @author 戴着假发的程序员
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AdminGuardInterceptor adminGuardInterceptor;

    public WebConfig(AdminGuardInterceptor adminGuardInterceptor) {
        this.adminGuardInterceptor = adminGuardInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(adminGuardInterceptor).addPathPatterns("/**");
    }
}
