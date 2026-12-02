package com.shangcheng.mall.order.config;

import java.time.Clock;
import java.util.Optional;

import com.shangcheng.mall.order.port.OrderAddressReader;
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

    @Bean
    @ConditionalOnMissingBean(OrderAddressReader.class)
    public OrderAddressReader fallbackOrderAddressReader() {
        return (userId, addressId) -> Optional.empty();
    }
}
