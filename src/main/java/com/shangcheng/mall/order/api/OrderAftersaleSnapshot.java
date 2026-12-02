package com.shangcheng.mall.order.api;

import java.time.Instant;
import java.util.List;

import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.RefundStatus;

public record OrderAftersaleSnapshot(
        String orderNo,
        long userId,
        OrderStatus orderStatus,
        RefundStatus refundStatus,
        String activeAftersaleNo,
        long payAmount,
        long refundedAmount,
        String currency,
        String paymentNo,
        Instant paidAt,
        Instant completedAt,
        boolean eligibleForRefundOnly,
        boolean eligibleForReturnAndRefund,
        List<OrderAftersaleItemSnapshot> items) {
}
