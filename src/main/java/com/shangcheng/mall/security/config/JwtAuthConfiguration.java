package com.shangcheng.mall.security.config;

import java.time.Clock;

import com.shangcheng.mall.security.jwt.JwtVerifier;
import com.shangcheng.mall.security.jwt.VerificationKeyRing;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * 只在非 dev/test 环境且 {@code mall.auth.mode=jwt} 时装配正式认证组件。
 * 密钥环在启动时一次性构建，配置缺失或格式错误会直接阻止启动，不会退化为匿名放行。
 */
@Configuration
@Profile("!dev & !test")
@ConditionalOnProperty(name = "mall.auth.mode", havingValue = "jwt")
@EnableConfigurationProperties(AuthProperties.class)
public class JwtAuthConfiguration {

    @Bean
    public VerificationKeyRing verificationKeyRing(AuthProperties properties, Clock clock) {
        return VerificationKeyRing.from(properties.getJws(), clock);
    }

    @Bean
    public JwtVerifier jwtVerifier(AuthProperties properties, VerificationKeyRing keyRing, Clock clock) {
        return new JwtVerifier(properties.getJws(), keyRing, clock);
    }
}
