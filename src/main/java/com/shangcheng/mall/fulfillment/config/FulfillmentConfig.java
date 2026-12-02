package com.shangcheng.mall.fulfillment.config;

import java.util.Optional;

import com.shangcheng.mall.fulfillment.domain.FulfillmentException;
import com.shangcheng.mall.fulfillment.port.OrderFulfillmentPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class FulfillmentConfig {

    /**
     * 未被交易模块适配前保证应用可启动。SC-007 注册真实适配器后此兜底自动失效。
     */
    @Bean
    @ConditionalOnMissingBean(OrderFulfillmentPort.class)
    public OrderFulfillmentPort unboundOrderFulfillmentPort() {
        return new OrderFulfillmentPort() {
            @Override
            public com.shangcheng.mall.fulfillment.port.FulfillmentTransition markShipped(String orderNo) {
                throw unbound();
            }

            @Override
            public com.shangcheng.mall.fulfillment.port.FulfillmentTransition confirmReceived(
                    long userId, String orderNo) {
                throw unbound();
            }

            @Override
            public Optional<Long> findOrderOwnerId(String orderNo) {
                throw unbound();
            }

            private FulfillmentException unbound() {
                return FulfillmentException.unavailable("FULFILLMENT_PORT_UNBOUND",
                        "Trade fulfillment port is not bound yet");
            }
        };
    }
}
