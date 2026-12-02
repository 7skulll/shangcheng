package com.shangcheng.mall.aftersale.port;

import java.time.Instant;
import java.util.List;

/**
 * 交易模块提供的订单售后视图。SC-010 由 {@code OrderAftersaleSnapshot} 适配而来。
 */
public record AftersaleOrderView(
        String orderNo,
        long userId,
        String orderStatus,
        String refundStatus,
        String activeAftersaleNo,
        long payAmount,
        long refundedAmount,
        String currency,
        String paymentNo,
        Instant paidAt,
        Instant completedAt,
        boolean eligibleForRefundOnly,
        boolean eligibleForReturnAndRefund,
        List<AftersaleItemView> items) {
}
