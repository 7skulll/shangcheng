package com.shangcheng.mall.payment.channel;

import java.time.Instant;
import java.util.Map;

public final class PaymentChannelModels {

    private PaymentChannelModels() {
    }

    public enum ChannelPaymentOutcome {
        PENDING,
        SUCCEEDED,
        CLOSED,
        FAILED,
        UNKNOWN
    }

    public enum ChannelCloseOutcome {
        CLOSED,
        ALREADY_PAID,
        FAILED,
        UNKNOWN
    }

    public enum ChannelRefundOutcome {
        SUCCEEDED,
        PROCESSING,
        FAILED,
        UNKNOWN
    }

    public enum CallbackBizType {
        PAYMENT,
        REFUND
    }

    public record ChannelCreatePaymentRequest(
            String paymentNo,
            String orderNo,
            long userId,
            long amount,
            String currency,
            Instant expireAt) {
    }

    public record ChannelQueryPaymentRequest(
            String paymentNo,
            String orderNo,
            String channelTradeNo) {
    }

    public record ChannelClosePaymentRequest(
            String paymentNo,
            String orderNo,
            String channelTradeNo) {
    }

    public record ChannelPaymentResult(
            ChannelPaymentOutcome outcome,
            String channelTradeNo,
            String payUrl,
            Long amount,
            String currency,
            Instant paidAt,
            String failureReason) {
    }

    public record ChannelCloseResult(
            ChannelCloseOutcome outcome,
            String channelTradeNo,
            Instant paidAt,
            String failureReason) {
    }

    public record ChannelCreateRefundRequest(
            String refundNo,
            String aftersaleNo,
            String orderNo,
            String paymentNo,
            String channelTradeNo,
            long refundAmount,
            long totalPaidAmount,
            String currency) {
    }

    public record ChannelQueryRefundRequest(
            String refundNo,
            String paymentNo,
            String channelRefundNo) {
    }

    public record ChannelRefundResult(
            ChannelRefundOutcome outcome,
            String channelRefundNo,
            Long amount,
            String currency,
            Instant refundedAt,
            String failureReason) {
    }

    public record ChannelCallbackRawRequest(
            String channel,
            Map<String, String> headers,
            String rawBody) {
    }

    public record VerifiedChannelCallback(
            String callbackEventId,
            CallbackBizType bizType,
            String bizNo,
            String orderNo,
            String channel,
            String merchantId,
            String channelTradeNo,
            long amount,
            String currency,
            String outcome,
            Instant occurredAt) {
    }
}
