package com.shangcheng.mall.integration;

import java.util.List;
import java.util.function.Supplier;

import com.shangcheng.mall.aftersale.domain.AftersaleException;
import com.shangcheng.mall.aftersale.domain.AftersaleType;
import com.shangcheng.mall.aftersale.port.AftersaleHold;
import com.shangcheng.mall.aftersale.port.AftersaleItemView;
import com.shangcheng.mall.aftersale.port.AftersaleOrderView;
import com.shangcheng.mall.aftersale.port.AftersaleRelease;
import com.shangcheng.mall.aftersale.port.AftersaleRestock;
import com.shangcheng.mall.aftersale.port.RefundOutcome;
import com.shangcheng.mall.aftersale.port.TradeAftersalePort;
import com.shangcheng.mall.order.api.AftersaleHoldOutcome;
import com.shangcheng.mall.order.api.AftersaleHoldResult;
import com.shangcheng.mall.order.api.AftersaleReleaseOutcome;
import com.shangcheng.mall.order.api.AftersaleReleaseResult;
import com.shangcheng.mall.order.api.AftersaleRestockResult;
import com.shangcheng.mall.order.api.OrderAftersaleSnapshot;
import com.shangcheng.mall.order.api.OrderAftersaleTradeService;
import com.shangcheng.mall.order.api.RefundExecutionResult;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.payment.domain.RefundRecordStatus;
import com.shangcheng.mall.review.domain.ReviewException;
import com.shangcheng.mall.review.port.OrderReviewPort;
import com.shangcheng.mall.review.port.ReviewableItem;
import com.shangcheng.mall.review.port.ReviewableOrder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AftersaleIntegrationConfiguration {

    @Bean
    TradeAftersalePort tradeAftersalePort(OrderAftersaleTradeService tradeService) {
        return new TradeAftersalePort() {
            @Override
            public AftersaleOrderView loadOrder(long userId, String orderNo) {
                OrderAftersaleSnapshot snapshot = translateAftersale(
                        () -> tradeService.getOrderSnapshotForAftersale(userId, orderNo));
                List<AftersaleItemView> items = snapshot.items().stream()
                        .map(i -> new AftersaleItemView(
                                i.orderItemId(),
                                i.skuId(),
                                i.productName(),
                                i.skuName(),
                                i.unitPrice(),
                                i.quantity(),
                                i.lineAmount()))
                        .toList();
                return new AftersaleOrderView(
                        snapshot.orderNo(),
                        snapshot.userId(),
                        snapshot.orderStatus().name(),
                        snapshot.refundStatus().name(),
                        snapshot.activeAftersaleNo(),
                        snapshot.payAmount(),
                        snapshot.refundedAmount(),
                        snapshot.currency(),
                        snapshot.paymentNo(),
                        snapshot.paidAt(),
                        snapshot.completedAt(),
                        snapshot.eligibleForRefundOnly(),
                        snapshot.eligibleForReturnAndRefund(),
                        items);
            }

            @Override
            public AftersaleHold hold(long userId, String orderNo, String aftersaleNo, AftersaleType type) {
                com.shangcheng.mall.order.domain.AftersaleType tradeType =
                        com.shangcheng.mall.order.domain.AftersaleType.valueOf(type.name());
                AftersaleHoldResult result = translateAftersale(
                        () -> tradeService.reserveAftersale(userId, orderNo, aftersaleNo, tradeType));
                return new AftersaleHold(
                        result.orderNo(),
                        result.aftersaleNo(),
                        result.orderStatus().name(),
                        result.refundableAmount(),
                        result.currency(),
                        result.paymentNo(),
                        result.outcome() == AftersaleHoldOutcome.ALREADY_RESERVED);
            }

            @Override
            public AftersaleRelease release(String orderNo, String aftersaleNo) {
                AftersaleReleaseResult result = translateAftersale(
                        () -> tradeService.releaseAftersale(orderNo, aftersaleNo));
                return new AftersaleRelease(result.outcome() == AftersaleReleaseOutcome.ALREADY_RELEASED);
            }

            @Override
            public AftersaleRestock restockForReturnAcceptance(String orderNo, String aftersaleNo) {
                AftersaleRestockResult result = translateAftersale(
                        () -> tradeService.restockForReturnAcceptance(orderNo, aftersaleNo));
                return new AftersaleRestock(result.restocked());
            }

            @Override
            public RefundOutcome executeMockRefund(String orderNo, String aftersaleNo,
                                                   boolean simulateFailure, String failureReason) {
                RefundExecutionResult result = translateAftersale(
                        () -> tradeService.executeMockRefund(orderNo, aftersaleNo, simulateFailure, failureReason));
                return new RefundOutcome(
                        result.refundNo(),
                        result.amount(),
                        result.currency(),
                        result.recordStatus().name(),
                        result.recordStatus() == RefundRecordStatus.SUCCEEDED,
                        result.restocked(),
                        result.failureReason(),
                        result.refundedAt());
            }
        };
    }

    @Bean
    OrderReviewPort orderReviewPort(OrderAftersaleTradeService tradeService) {
        return (userId, orderNo) -> {
            try {
                OrderAftersaleSnapshot snapshot = tradeService.getOrderSnapshotForAftersale(userId, orderNo);
                List<ReviewableItem> items = snapshot.items().stream()
                        .map(i -> new ReviewableItem(
                                i.orderItemId(),
                                i.skuId(),
                                i.productName(),
                                i.skuName()))
                        .toList();
                return new ReviewableOrder(
                        snapshot.orderNo(),
                        snapshot.userId(),
                        snapshot.orderStatus().name(),
                        items);
            } catch (TradeException ex) {
                throw new ReviewException(ex.getStatus(), ex.getCode(), ex.getMessage());
            }
        };
    }

    private static <T> T translateAftersale(Supplier<T> action) {
        try {
            return action.get();
        } catch (TradeException ex) {
            throw new AftersaleException(ex.getStatus(), ex.getCode(), ex.getMessage());
        }
    }
}
