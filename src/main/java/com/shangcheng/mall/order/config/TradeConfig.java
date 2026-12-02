package com.shangcheng.mall.order.config;

import java.time.Clock;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(TradeProperties.class)
public class TradeConfig {

    @Bean
    @ConditionalOnMissingBean
    public Clock tradeClock() {
        return Clock.systemUTC();
    }
}
