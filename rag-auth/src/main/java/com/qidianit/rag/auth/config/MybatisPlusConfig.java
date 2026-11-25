package com.qidianit.rag.auth.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 配置
 *
 * <p>两个坑写在这里，省得学生踩：
 * <ol>
 *   <li><b>分页插件必须手动注册</b>。不注册的话 {@code page()} 不报错，
 *       但会"悄悄"查出全表再内存分页——数据量一大就 OOM，是最阴的性能坑；</li>
 *   <li>MyBatis-Plus 3.5.9 起分页插件依赖 {@code mybatis-plus-jsqlparser}，
 *       pom 里少这个依赖会直接 {@code ClassNotFoundException}。</li>
 * </ol>
 *
 * @author 戴着假发的程序员
 */
@Configuration
@MapperScan("com.qidianit.rag.auth.mapper")
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        PaginationInnerInterceptor pagination = new PaginationInnerInterceptor(DbType.MYSQL);
        // 单页最多 200 条：防止前端传 pageSize=999999 把库拖死
        pagination.setMaxLimit(200L);
        interceptor.addInnerInterceptor(pagination);
        return interceptor;
    }
}
