package com.shangcheng.mall.aftersale.config;

import com.shangcheng.mall.aftersale.domain.AftersaleException;
import com.shangcheng.mall.aftersale.domain.AftersaleType;
import com.shangcheng.mall.aftersale.port.AftersaleHold;
import com.shangcheng.mall.aftersale.port.AftersaleOrderView;
import com.shangcheng.mall.aftersale.port.AftersaleRelease;
import com.shangcheng.mall.aftersale.port.AftersaleRestock;
import com.shangcheng.mall.aftersale.port.RefundOutcome;
import com.shangcheng.mall.aftersale.port.TradeAftersalePort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AftersaleConfig {

    /**
     * 未被交易模块适配前保证应用可启动。SC-010 注册真实适配器后此兜底自动失效。
     */
    @Bean
    @ConditionalOnMissingBean(TradeAftersalePort.class)
    public TradeAftersalePort unboundTradeAftersalePort() {
        return new TradeAftersalePort() {
            @Override
            public AftersaleOrderView loadOrder(long userId, String orderNo) {
                throw unbound();
            }

            @Override
            public AftersaleHold hold(long userId, String orderNo, String aftersaleNo, AftersaleType type) {
                throw unbound();
            }

            @Override
            public AftersaleRelease release(String orderNo, String aftersaleNo) {
                throw unbound();
            }

            @Override
            public AftersaleRestock restockForReturnAcceptance(String orderNo, String aftersaleNo) {
                throw unbound();
            }

            @Override
            public RefundOutcome executeMockRefund(String orderNo, String aftersaleNo,
                                                  boolean simulateFailure, String failureReason) {
                throw unbound();
            }

            private AftersaleException unbound() {
                return AftersaleException.unavailable("AFTERSALE_PORT_UNBOUND",
                        "Trade aftersale port is not bound yet");
            }
        };
    }
}
