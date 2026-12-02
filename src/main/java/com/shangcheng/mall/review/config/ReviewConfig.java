package com.shangcheng.mall.review.config;

import com.shangcheng.mall.review.domain.ReviewException;
import com.shangcheng.mall.review.port.OrderReviewPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ReviewConfig {

    /**
     * 未被交易模块适配前保证应用可启动。SC-010 注册真实适配器后此兜底自动失效。
     */
    @Bean
    @ConditionalOnMissingBean(OrderReviewPort.class)
    public OrderReviewPort unboundOrderReviewPort() {
        return (userId, orderNo) -> {
            throw ReviewException.unavailable("REVIEW_PORT_UNBOUND", "Order review port is not bound yet");
        };
    }
}
