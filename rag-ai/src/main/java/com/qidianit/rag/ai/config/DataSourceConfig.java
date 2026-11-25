package com.qidianit.rag.ai.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import javax.sql.DataSource;

/**
 * 双数据源
 *
 * <p>MySQL 是主库（会话 / 消息 / 模型配置，能写），PostgreSQL 是只读库
 * （kb_chunk / kb_knowledge，只查向量）。两个库分属不同服务，这里对 PG 只读不写。
 *
 * <p><b>为什么主数据源必须手写</b>：{@code DataSourceAutoConfiguration} 上挂着
 * {@code @ConditionalOnMissingBean(DataSource.class)}——容器里只要出现任意一个
 * DataSource，它就整体退让，包括本来该自动创建的那个主数据源。
 * 于是加了 {@code pgDataSource} 之后 {@code spring.datasource.url} 就没人读了，
 * MyBatis 启动直接报 {@code Failed to determine a suitable driver class}。
 * 解法是把主数据源也显式声明出来并标 {@code @Primary}，让 MyBatis 有默认可挑。
 *
 * <p><b>为什么不给 PG 也配一套 MyBatis</b>：那要复制 SqlSessionFactoryBean、
 * 事务管理器、Mapper 扫描路径四五个 Bean，两套 MyBatis 的 Mapper 扫描还容易互相覆盖。
 * 跨库只读查询用 JdbcTemplate 一条路走到底，够用且不会配错。
 *
 * @author 戴着假发的程序员
 */
@Configuration
public class DataSourceConfig {

    /**
     * 主库配置绑定（url / username / password / driver-class-name 都在 spring.datasource 下）
     *
     * @return 数据源属性对象
     */
    @Bean
    @Primary
    @ConfigurationProperties(prefix = "spring.datasource")
    public DataSourceProperties masterDataSourceProperties() {
        return new DataSourceProperties();
    }

    /**
     * 主库：MySQL，MyBatis 默认用它
     *
     * @param properties 主库配置
     * @return Hikari 数据源
     */
    @Bean
    @Primary
    public DataSource dataSource(DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
    }

    /**
     * 只读库：PostgreSQL（pgvector 所在库）
     *
     * @param url      连接串，取自 Nacos 的 rag.pg.url
     * @param username 用户名
     * @param password 密码
     * @param poolSize 连接池大小，检索是同步调用，池子不宜过大也不宜为 1
     * @return 独立命名的 Hikari 数据源，不与主库抢 spring.datasource
     */
    @Bean("pgDataSource")
    public DataSource pgDataSource(@Value("${rag.pg.url}") String url,
                                   @Value("${rag.pg.username}") String username,
                                   @Value("${rag.pg.password}") String password,
                                   @Value("${rag.pg.pool-size:10}") int poolSize) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(url);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        dataSource.setMaximumPoolSize(poolSize);
        dataSource.setPoolName("rag-pg-pool");
        return dataSource;
    }

    /**
     * 检索专用模板
     *
     * <p>用 {@link NamedParameterJdbcTemplate} 而不是 JdbcTemplate：检索 SQL 里
     * 同一个向量参数要出现两次（一次算相似度、一次排序），命名参数可以复用，
     * 位置参数得传两遍还得保证顺序不错。
     *
     * @param dataSource 上一步的 PG 数据源
     * @return 绑定 PG 的命名参数模板
     */
    @Bean("pgJdbcTemplate")
    public NamedParameterJdbcTemplate pgJdbcTemplate(@Qualifier("pgDataSource") DataSource dataSource) {
        return new NamedParameterJdbcTemplate(dataSource);
    }
}
