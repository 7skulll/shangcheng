package com.shangcheng.mall.order.api;

import com.shangcheng.mall.order.domain.OrderStatus;

public record AftersaleHoldResult(
        String orderNo,
        String aftersaleNo,
        OrderStatus orderStatus,
        long refundableAmount,
        String currency,
        String paymentNo,
        AftersaleHoldOutcome outcome) {
}
