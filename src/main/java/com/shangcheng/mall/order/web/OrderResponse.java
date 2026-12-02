package com.shangcheng.mall.order.web;

import java.time.Instant;
import java.util.List;

import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.RefundStatus;

public record OrderResponse(
        String orderNo,
        long userId,
        OrderStatus status,
        RefundStatus refundStatus,
        String activeAftersaleNo,
        long refundedAmount,
        Instant refundedAt,
        String currency,
        long totalAmount,
        Long couponId,
        long discountAmount,
        long payAmount,
        Instant expireAt,
        Instant paidAt,
        Instant shippedAt,
        Instant completedAt,
        Instant closedAt,
        String closeReason,
        OrderAddressResponse address,
        Instant createdAt,
        List<OrderItemResponse> items) {
}
