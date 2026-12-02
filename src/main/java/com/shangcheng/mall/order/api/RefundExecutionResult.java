package com.shangcheng.mall.order.api;

import java.time.Instant;

import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.RefundStatus;
import com.shangcheng.mall.payment.domain.RefundRecordStatus;

public record RefundExecutionResult(
        String refundNo,
        String aftersaleNo,
        String orderNo,
        String paymentNo,
        long amount,
        String currency,
        RefundRecordStatus recordStatus,
        OrderStatus orderStatus,
        RefundStatus orderRefundStatus,
        boolean restocked,
        String failureReason,
        Instant refundedAt) {
}
