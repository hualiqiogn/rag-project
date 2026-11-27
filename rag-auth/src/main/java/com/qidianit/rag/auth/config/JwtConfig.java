package com.qidianit.rag.auth.config;

import com.qidianit.rag.common.jwt.JwtTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * JWT Bean 装配（与网关共用同一密钥）
 *
 * @author 戴着假发的程序员
 */
@Configuration
public class JwtConfig {

    @Bean
    public JwtTemplate jwtTemplate(@Value("${jwt.secret}") String secret,
                                   @Value("${jwt.expire-millis}") long expireMillis,
                                   @Value("${jwt.refresh-expire-millis:604800000}") long refreshExpireMillis) {
        return new JwtTemplate(secret, expireMillis, refreshExpireMillis);
    }
}
