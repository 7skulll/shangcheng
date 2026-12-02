package com.shangcheng.mall.messaging.config;

import java.time.Instant;
import java.util.List;

import com.shangcheng.mall.messaging.api.ExpiredOrderSummary;
import com.shangcheng.mall.messaging.api.OrderCloseActionResult;
import com.shangcheng.mall.messaging.api.OrderExpiryGateway;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(MessagingProperties.class)
public class MessagingConfiguration {

    @Bean
    @ConditionalOnMissingBean(OrderExpiryGateway.class)
    public OrderExpiryGateway fallbackOrderExpiryGateway() {
        return new OrderExpiryGateway() {
            @Override
            public OrderCloseActionResult closeExpiredOrder(String orderNo, Instant now) {
                throw new IllegalStateException("No OrderExpiryGateway implementation wired for order " + orderNo);
            }

            @Override
            public List<ExpiredOrderSummary> findExpiredPendingOrders(Instant now,
                                                                      Instant afterExpireAt,
                                                                      String afterOrderNo,
                                                                      int limit) {
                return List.of();
            }
        };
    }
}
