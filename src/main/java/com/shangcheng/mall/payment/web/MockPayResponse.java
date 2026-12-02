package com.shangcheng.mall.payment.web;

import java.time.Instant;

import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.payment.domain.PaymentStatus;

public record MockPayResponse(
        String paymentNo,
        String orderNo,
        OrderStatus orderStatus,
        PaymentStatus paymentStatus,
        String channel,
        String currency,
        long amount,
        Instant paidAt) {
}
