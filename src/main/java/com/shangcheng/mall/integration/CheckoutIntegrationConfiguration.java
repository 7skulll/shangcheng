package com.shangcheng.mall.integration;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.shangcheng.mall.cart.api.CartCheckoutService;
import com.shangcheng.mall.catalog.api.CatalogQueryService;
import com.shangcheng.mall.messaging.api.ExpiredOrderSummary;
import com.shangcheng.mall.messaging.api.OrderCloseActionResult;
import com.shangcheng.mall.messaging.api.OrderExpiryGateway;
import com.shangcheng.mall.messaging.api.OutboxCommand;
import com.shangcheng.mall.messaging.api.OutboxService;
import com.shangcheng.mall.order.api.OrderExpiryService;
import com.shangcheng.mall.order.port.CartCheckoutItem;
import com.shangcheng.mall.order.port.CartCheckoutPort;
import com.shangcheng.mall.order.port.CartItemVersion;
import com.shangcheng.mall.order.port.CatalogSkuReader;
import com.shangcheng.mall.order.port.CurrentUserProvider;
import com.shangcheng.mall.order.port.OrderOutboxPort;
import com.shangcheng.mall.order.port.SkuCheckoutSnapshot;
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
    OrderOutboxPort checkoutOutbox(OutboxService outbox) {
        return command -> outbox.saveInCurrentTransaction(new OutboxCommand(
                command.eventId(), command.eventType(), command.orderNo(), command.occurredAt(), command.expireAt()));
    }

    @Bean
    OrderExpiryGateway tradeExpiryGateway(OrderExpiryService orders) {
        return new OrderExpiryGateway() {
            @Override
            public OrderCloseActionResult closeExpiredOrder(String orderNo, Instant now) {
                return switch (orders.closeExpiredOrder(orderNo).outcome()) {
                    case CLOSED -> OrderCloseActionResult.CLOSED;
                    case ALREADY_CLOSED -> OrderCloseActionResult.ALREADY_CLOSED;
                    case ALREADY_PAID -> OrderCloseActionResult.ALREADY_PAID;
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
