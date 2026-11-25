package com.qidianit.rag.ingest.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 配置（本服务连的是 PostgreSQL，不是 MySQL）
 *
 * <p>和 rag-auth 那份配置只差一个枚举值，但这个值写错不会报错，
 * 只会生成 MySQL 的 {@code limit ?, ?} 语法，然后 PG 抛
 * {@code syntax error at or near ","}——排查半天才发现是方言问题。
 *
 * @author 戴着假发的程序员
 */
@Configuration
@MapperScan("com.qidianit.rag.ingest.mapper")
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        PaginationInnerInterceptor pagination = new PaginationInnerInterceptor(DbType.POSTGRE_SQL);
        // 单页上限 200 条：防止 pageSize=999999 把库拖死
        pagination.setMaxLimit(200L);
        interceptor.addInnerInterceptor(pagination);
        return interceptor;
    }
}
