package com.shangcheng.mall.integration;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.cart.api.CartCheckoutService;
import com.shangcheng.mall.catalog.api.CatalogQueryService;
import com.shangcheng.mall.messaging.api.BusinessOutboxCommand;
import com.shangcheng.mall.messaging.api.ExpiredOrderSummary;
import com.shangcheng.mall.messaging.api.OrderCloseActionResult;
import com.shangcheng.mall.messaging.api.OrderCompletedEvent;
import com.shangcheng.mall.messaging.api.OrderExpiryGateway;
import com.shangcheng.mall.messaging.api.OrderPaidEvent;
import com.shangcheng.mall.messaging.api.OrderRefundedEvent;
import com.shangcheng.mall.messaging.api.OutboxCommand;
import com.shangcheng.mall.messaging.api.OutboxService;
import com.shangcheng.mall.messaging.api.TradeEventTypes;
import com.shangcheng.mall.order.api.OrderExpiryService;
import com.shangcheng.mall.order.port.CartCheckoutItem;
import com.shangcheng.mall.order.port.CartCheckoutPort;
import com.shangcheng.mall.order.port.CartItemVersion;
import com.shangcheng.mall.order.port.CatalogSkuReader;
import com.shangcheng.mall.order.port.CurrentUserProvider;
import com.shangcheng.mall.order.port.OrderCompletedOutboxCommand;
import com.shangcheng.mall.order.port.OrderExpiryOutboxCommand;
import com.shangcheng.mall.order.port.OrderOutboxPort;
import com.shangcheng.mall.order.port.OrderPaidOutboxCommand;
import com.shangcheng.mall.order.port.OrderRefundedOutboxCommand;
import com.shangcheng.mall.order.port.SkuCheckoutSnapshot;
import com.shangcheng.mall.payment.service.PaymentOrchestrationService;
import com.shangcheng.mall.user.api.AuthContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class CheckoutIntegrationConfiguration {

    @Bean
    CatalogSkuReader checkoutCatalogReader(CatalogQueryService catalog) {
        return skuIds -> catalog.getSkuSnapshotsFromDb(skuIds).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> {
                    var sku = entry.getValue();
                    return new SkuCheckoutSnapshot(
                            sku.skuId(), sku.productName(), sku.skuName(), sku.sellable(), sku.unitPriceFen());
                }));
    }

    @Bean
    CartCheckoutPort checkoutCartPort(CartCheckoutService cart) {
        return new CartCheckoutPort() {
            @Override
            public List<CartCheckoutItem> getSelectedItems(long userId) {
                return cart.listSelectedItems(userId).stream()
                        .map(item -> new CartCheckoutItem(item.skuId(), item.quantity(), item.version()))
                        .toList();
            }

            @Override
            public void clearCheckedOutItems(long userId, List<CartItemVersion> items) {
                cart.removeMatchingVersionItems(userId, items.stream()
                        .map(item -> new com.shangcheng.mall.cart.api.CartItemVersion(
                                item.skuId(), item.cartVersion()))
                        .toList());
            }
        };
    }

    @Bean
    CurrentUserProvider checkoutCurrentUser(AuthContext auth) {
        return auth::requireCurrentUserId;
    }

    @Bean
    OrderOutboxPort checkoutOutbox(OutboxService outbox, ObjectMapper objectMapper) {
        return new OrderOutboxPort() {
            @Override
            public void saveOrderExpiryRequested(OrderExpiryOutboxCommand command) {
                outbox.saveInCurrentTransaction(new OutboxCommand(
                        command.eventId(), command.eventType(), command.orderNo(), command.occurredAt(), command.expireAt()));
            }

            @Override
            public void saveOrderPaid(OrderPaidOutboxCommand command) {
                OrderPaidEvent event = new OrderPaidEvent(
                        command.eventId(),
                        command.orderNo(),
                        command.userId(),
                        command.payAmount(),
                        command.paidAt(),
                        command.occurredAt());
                outbox.saveBusinessEventInCurrentTransaction(new BusinessOutboxCommand(
                        command.eventId(),
                        TradeEventTypes.ORDER_PAID,
                        command.orderNo(),
                        serialize(objectMapper, event),
                        command.occurredAt()));
            }

            @Override
            public void saveOrderCompleted(OrderCompletedOutboxCommand command) {
                OrderCompletedEvent event = new OrderCompletedEvent(
                        command.eventId(),
                        command.orderNo(),
                        command.userId(),
                        command.payAmount(),
                        command.completedAt(),
                        command.occurredAt());
                outbox.saveBusinessEventInCurrentTransaction(new BusinessOutboxCommand(
                        command.eventId(),
                        TradeEventTypes.ORDER_COMPLETED,
                        command.orderNo(),
                        serialize(objectMapper, event),
                        command.occurredAt()));
            }

            @Override
            public void saveOrderRefunded(OrderRefundedOutboxCommand command) {
                OrderRefundedEvent event = new OrderRefundedEvent(
                        command.eventId(),
                        command.orderNo(),
                        command.aftersaleNo(),
                        command.userId(),
                        command.refundAmount(),
                        command.refundedAt(),
                        command.occurredAt());
                outbox.saveBusinessEventInCurrentTransaction(new BusinessOutboxCommand(
                        command.eventId(),
                        TradeEventTypes.ORDER_REFUNDED,
                        command.orderNo(),
                        serialize(objectMapper, event),
                        command.occurredAt()));
            }
        };
    }

    private static String serialize(ObjectMapper objectMapper, Object event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize business outbox event", e);
        }
    }

    @Bean
    OrderExpiryGateway tradeExpiryGateway(OrderExpiryService orders,
                                          PaymentOrchestrationService paymentOrchestrationService) {
        return new OrderExpiryGateway() {
            @Override
            public OrderCloseActionResult closeExpiredOrder(String orderNo, Instant now) {
                return switch (paymentOrchestrationService.closeExpiredOrderWithChannelCheck(orderNo).outcome()) {
                    case CLOSED -> OrderCloseActionResult.CLOSED;
                    case ALREADY_CLOSED -> OrderCloseActionResult.ALREADY_CLOSED;
                    case ALREADY_PAID -> OrderCloseActionResult.ALREADY_PAID;
                    case PENDING_VERIFICATION -> OrderCloseActionResult.PENDING_VERIFICATION;
                    case NOT_EXPIRED -> OrderCloseActionResult.NOT_EXPIRED;
                    case NOT_FOUND -> OrderCloseActionResult.NOT_FOUND;
                };
            }

            @Override
            public List<ExpiredOrderSummary> findExpiredPendingOrders(
                    Instant now, Instant afterExpireAt, String afterOrderNo, int limit) {
                return orders.findExpiredPendingOrders(now, afterExpireAt, afterOrderNo, limit).stream()
                        .map(order -> new ExpiredOrderSummary(order.orderNo(), order.expireAt()))
                        .toList();
            }
        };
    }
}
