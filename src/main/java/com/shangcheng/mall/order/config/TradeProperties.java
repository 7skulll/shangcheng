package com.shangcheng.mall.order.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "mall.trade")
public class TradeProperties {

    private Duration orderTimeout = Duration.ofMinutes(15);

    public Duration getOrderTimeout() {
        return orderTimeout;
    }

    public void setOrderTimeout(Duration orderTimeout) {
        if (orderTimeout == null || orderTimeout.isZero() || orderTimeout.isNegative()) {
            throw new IllegalArgumentException("mall.trade.order-timeout must be positive");
        }
        this.orderTimeout = orderTimeout;
    }
}
