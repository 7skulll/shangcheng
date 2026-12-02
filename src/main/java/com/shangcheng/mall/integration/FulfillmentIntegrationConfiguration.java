package com.shangcheng.mall.integration;

import java.util.Optional;
import java.util.function.Supplier;

import com.shangcheng.mall.address.api.AddressQueryService;
import com.shangcheng.mall.fulfillment.domain.FulfillmentException;
import com.shangcheng.mall.fulfillment.port.FulfillmentOutcome;
import com.shangcheng.mall.fulfillment.port.FulfillmentTransition;
import com.shangcheng.mall.fulfillment.port.OrderFulfillmentPort;
import com.shangcheng.mall.order.api.OrderFulfillmentResult;
import com.shangcheng.mall.order.api.OrderFulfillmentService;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.order.port.OrderAddressReader;
import com.shangcheng.mall.order.port.OrderAddressSnapshot;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class FulfillmentIntegrationConfiguration {

    @Bean
    OrderAddressReader orderAddressReader(AddressQueryService addresses) {
        return (userId, addressId) -> addresses.findOwnedAddress(userId, addressId)
                .map(address -> new OrderAddressSnapshot(address.addressId(), address.receiverName(),
                        address.receiverPhone(), address.receiverAddress()));
    }

    @Bean
    OrderFulfillmentPort orderFulfillmentPort(OrderFulfillmentService orders) {
        return new OrderFulfillmentPort() {
            @Override
            public FulfillmentTransition markShipped(String orderNo) {
                return transition(() -> orders.markOrderShipped(orderNo));
            }

            @Override
            public FulfillmentTransition confirmReceived(long userId, String orderNo) {
                return transition(() -> orders.confirmOrderReceived(userId, orderNo));
            }

            @Override
            public Optional<Long> findOrderOwnerId(String orderNo) {
                return orders.findOrderOwnerId(orderNo);
            }
        };
    }

    private static FulfillmentTransition transition(Supplier<OrderFulfillmentResult> action) {
        try {
            OrderFulfillmentResult result = action.get();
            FulfillmentOutcome outcome = switch (result.outcome()) {
                case SHIPPED, COMPLETED -> FulfillmentOutcome.APPLIED;
                case ALREADY_SHIPPED, ALREADY_COMPLETED -> FulfillmentOutcome.ALREADY_APPLIED;
            };
            return new FulfillmentTransition(result.orderNo(), result.status().name(), outcome, result.transitionedAt());
        } catch (TradeException ex) {
            throw new FulfillmentException(ex.getStatus(), ex.getCode(), ex.getMessage());
        }
    }
}
