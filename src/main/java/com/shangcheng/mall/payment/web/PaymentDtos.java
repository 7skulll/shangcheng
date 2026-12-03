package com.shangcheng.mall.payment.web;

import java.time.Instant;

import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.payment.domain.PaymentStatus;

public final class PaymentDtos {

    private PaymentDtos() {
    }

    public record PaymentResponse(
            String paymentNo,
            String orderNo,
            OrderStatus orderStatus,
            PaymentStatus paymentStatus,
            String channel,
            String merchantId,
            String productCode,
            String channelTradeNo,
            String payUrl,
            String currency,
            long amount,
            Instant paidAt,
            Instant nextVerifyAt,
            String failureReason) {
    }

    public record CallbackAckResponse(
            String callbackEventId,
            String bizNo,
            boolean duplicate,
            String status) {
    }
}
