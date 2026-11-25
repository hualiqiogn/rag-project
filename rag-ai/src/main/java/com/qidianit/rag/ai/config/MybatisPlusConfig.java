package com.qidianit.rag.ai.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 配置
 *
 * <p>本服务的 MyBatis 只连 MySQL（会话 / 消息）；PG 那条腿是 JdbcTemplate，
 * 不进 MyBatis，所以这里的方言只能是 {@link DbType#MYSQL}。
 * 写成 POSTGRE_SQL 的话分页会生成 {@code limit ? offset ?} 之外的方言语法，
 * 在 MySQL 上直接语法错误。
 *
 * @author 戴着假发的程序员
 */
@Configuration
@MapperScan("com.qidianit.rag.ai.mapper")
public class MybatisPlusConfig {

    /**
     * 分页插件
     *
     * <p>不注册插件 {@code page()} 不报错，但会查出全表再内存分页——
     * 数据量一大就 OOM，属于"不报错的错"。
     *
     * @return 拦截器链
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        PaginationInnerInterceptor pagination = new PaginationInnerInterceptor(DbType.MYSQL);
        // 单页上限 200：防止 pageSize=999999 把库拖死
        pagination.setMaxLimit(200L);
        interceptor.addInnerInterceptor(pagination);
        return interceptor;
    }
}
