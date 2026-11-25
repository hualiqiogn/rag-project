package com.qidianit.rag.common.config;

import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 全局 JSON 序列化约定
 *
 * <p><b>为什么需要这个类</b>：Nacos 里配的
 * {@code spring.jackson.date-format: yyyy-MM-dd HH:mm:ss} <b>只对 {@code java.util.Date} 生效</b>，
 * 对 Java 8 的 {@code LocalDateTime} 完全无效——后者默认走 ISO-8601，
 * 序列化出来是 {@code 2026-10-29T20:20:37}，中间那个 {@code T} 直接进前端表格，
 * 又丑又难对齐。正确姿势是给 JavaTimeModule 注册自定义序列化器。
 *
 * <p>第二个约定是 <b>Long 转 String，本阶段先不开</b>：雪花 ID 有 19 位，
 * 超过 JS 的 {@code Number.MAX_SAFE_INTEGER}（2^53-1，16 位），前端会丢精度。
 * 本项目主键目前是数据库自增，不会到那个量级；而一旦开了这个开关，
 * 前端所有 {@code id} 都变成字符串，{@code parentId === 0} 这类数字比较会静默失效。
 * 等真的要换雪花 ID 时再统一开，并同步改前端的比较逻辑——<b>不做提前优化</b>。
 *
 * <p>本类放在 rag-common，各模块启动类的 {@code scanBasePackages = "com.qidianit.rag"}
 * 会把它扫进去，所有服务的 JSON 格式天然一致——这正是"公共模块"的意义。
 *
 * @author 戴着假发的程序员
 */
@Configuration
public class JacksonConfig {

    public static final String DATE_TIME_PATTERN = "yyyy-MM-dd HH:mm:ss";
    public static final String DATE_PATTERN = "yyyy-MM-dd";

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer jacksonCustomizer() {
        DateTimeFormatter dateTime = DateTimeFormatter.ofPattern(DATE_TIME_PATTERN);
        DateTimeFormatter date = DateTimeFormatter.ofPattern(DATE_PATTERN);

        return builder -> {
            builder.serializerByType(LocalDateTime.class, new LocalDateTimeSerializer(dateTime));
            builder.deserializerByType(LocalDateTime.class, new LocalDateTimeDeserializer(dateTime));
            builder.serializerByType(LocalDate.class, new LocalDateSerializer(date));
            builder.deserializerByType(LocalDate.class, new LocalDateDeserializer(date));
        };
    }
}
