package com.shangcheng.mall.payment.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import com.shangcheng.mall.order.api.OrderCloseOutcome;
import com.shangcheng.mall.order.api.OrderCloseResult;
import com.shangcheng.mall.order.api.OrderExpiryService;
import com.shangcheng.mall.order.api.RefundExecutionResult;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.RefundStatus;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.CallbackBizType;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCallbackRawRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCloseOutcome;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelClosePaymentRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCloseResult;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCreatePaymentRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCreateRefundRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelPaymentOutcome;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelPaymentResult;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelQueryPaymentRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelQueryRefundRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelRefundOutcome;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelRefundResult;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.VerifiedChannelCallback;
import com.shangcheng.mall.payment.channel.PaymentChannelPort;
import com.shangcheng.mall.payment.channel.PaymentChannelRegistry;
import com.shangcheng.mall.payment.domain.PaymentCallbackEventEntity;
import com.shangcheng.mall.payment.domain.PaymentRecordEntity;
import com.shangcheng.mall.payment.domain.PaymentStatus;
import com.shangcheng.mall.payment.domain.RefundRecordEntity;
import com.shangcheng.mall.payment.domain.RefundRecordStatus;
import com.shangcheng.mall.payment.mapper.PaymentCallbackEventMapper;
import com.shangcheng.mall.payment.mapper.PaymentRecordMapper;
import com.shangcheng.mall.payment.mapper.RefundRecordMapper;
import com.shangcheng.mall.payment.web.PaymentDtos;
import org.springframework.stereotype.Service;

/**
 * Non-transactional payment/close/refund orchestration layer.
 * Enforces strict separation: external channel calls execute OUTSIDE DB transactions,
 * and local state transitions converge through PaymentTxService.
 */
@Service
public class PaymentOrchestrationService {

    private final PaymentTxService txService;
    private final PaymentChannelRegistry channelRegistry;
    private final TradeOrderMapper orderMapper;
    private final PaymentRecordMapper paymentRecordMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final PaymentCallbackEventMapper callbackEventMapper;
    private final OrderExpiryService orderExpiryService;
    private final Clock clock;

    public PaymentOrchestrationService(PaymentTxService txService,
                                       PaymentChannelRegistry channelRegistry,
                                       TradeOrderMapper orderMapper,
                                       PaymentRecordMapper paymentRecordMapper,
                                       RefundRecordMapper refundRecordMapper,
                                       PaymentCallbackEventMapper callbackEventMapper,
                                       OrderExpiryService orderExpiryService,
                                       Clock clock) {
        this.txService = txService;
        this.channelRegistry = channelRegistry;
        this.orderMapper = orderMapper;
        this.paymentRecordMapper = paymentRecordMapper;
        this.refundRecordMapper = refundRecordMapper;
        this.callbackEventMapper = callbackEventMapper;
        this.orderExpiryService = orderExpiryService;
        this.clock = clock;
    }

    public PaymentDtos.PaymentResponse initiatePayment(long userId, String orderNo) {
        PaymentChannelPort defaultChannel = channelRegistry.defaultChannel().orElse(null);
        PaymentTxService.PreparedPayment prepared = txService.preparePaymentRequest(
                userId, orderNo,
                defaultChannel == null ? null : defaultChannel.channelCode(),
                defaultChannel == null ? null : defaultChannel.merchantId(),
                defaultChannel == null ? null : defaultChannel.productCode());

        PaymentRecordEntity payment = prepared.payment();
        if (!prepared.needsChannelCreate() && !prepared.needsChannelQuery()) {
            return toResponse(payment, prepared.orderStatus());
        }

        PaymentChannelPort channel = channelRegistry.getRequired(payment.getChannel());
        if (prepared.needsChannelQuery()) {
            return queryAndReconcilePayment(payment, channel);
        }

        // External channel call strictly outside DB transaction.
        ChannelPaymentResult channelResult;
        try {
            channelResult = channel.createPayment(new ChannelCreatePaymentRequest(
                    payment.getPaymentNo(),
                    payment.getOrderNo(),
                    payment.getUserId(),
                    payment.getAmount(),
                    payment.getCurrency(),
                    prepared.expireAt()));
        } catch (Exception ex) {
            PaymentRecordEntity verifying = txService.markPaymentVerifying(
                    payment.getPaymentNo(), "Channel create exception: " + ex.getMessage(), now().plusSeconds(30));
            return toResponse(verifying, prepared.orderStatus());
        }

        if (channelResult.outcome() == ChannelPaymentOutcome.SUCCEEDED) {
            PaymentTxService.PaymentConfirmResult confirmed = txService.confirmPaymentSucceeded(
                    payment.getPaymentNo(),
                    channel.channelCode(),
                    channel.merchantId(),
                    channelResult.channelTradeNo(),
                    channelResult.amount() == null ? payment.getAmount() : channelResult.amount(),
                    channelResult.currency() == null ? payment.getCurrency() : channelResult.currency(),
                    channelResult.paidAt(),
                    null);
            return toResponse(confirmed.payment(), confirmed.orderStatus());
        }

        PaymentRecordEntity updated = txService.recordChannelCreationResult(payment.getPaymentNo(), channelResult);
        return toResponse(updated, prepared.orderStatus());
    }

    public PaymentDtos.PaymentResponse queryPayment(long userId, String orderNo) {
        TradeOrderEntity order = orderMapper.findByOrderNo(orderNo);
        if (order == null) {
            throw TradeException.notFound("ORDER_NOT_FOUND", "Order not found: " + orderNo);
        }
        if (order.getUserId() != userId) {
            throw TradeException.forbidden("ORDER_FORBIDDEN", "Access denied to order: " + orderNo);
        }
        PaymentRecordEntity payment = paymentRecordMapper.findByOrderNo(orderNo);
        if (payment == null) {
            throw TradeException.notFound("PAYMENT_NOT_FOUND", "Payment request not found for order: " + orderNo);
        }

        OrderStatus orderStatus = OrderStatus.valueOf(order.getStatus());
        PaymentStatus paymentStatus = PaymentStatus.valueOf(payment.getStatus());
        if ((paymentStatus == PaymentStatus.PENDING || paymentStatus == PaymentStatus.VERIFYING)
                && channelRegistry.supports(payment.getChannel())) {
            PaymentChannelPort channel = channelRegistry.getRequired(payment.getChannel());
            return queryAndReconcilePayment(payment, channel);
        }
        return toResponse(payment, orderStatus);
    }

    public PaymentDtos.CallbackAckResponse handleCallback(String channelCode, ChannelCallbackRawRequest rawRequest) {
        PaymentChannelPort channel = channelRegistry.getRequired(channelCode);
        VerifiedChannelCallback verified = channel.verifyCallback(rawRequest);

        PaymentCallbackEventEntity existing = callbackEventMapper.findByChannelAndEventId(
                verified.channel(), verified.merchantId(), verified.callbackEventId());
        if (existing != null) {
            return new PaymentDtos.CallbackAckResponse(
                    verified.callbackEventId(), verified.bizNo(), true, existing.getStatus());
        }

        if (verified.bizType() == CallbackBizType.PAYMENT) {
            if ("SUCCEEDED".equalsIgnoreCase(verified.outcome())) {
                PaymentTxService.PaymentConfirmResult result = txService.confirmPaymentSucceeded(
                        verified.bizNo(),
                        verified.channel(),
                        verified.merchantId(),
                        verified.channelTradeNo(),
                        verified.amount(),
                        verified.currency(),
                        verified.occurredAt(),
                        verified.callbackEventId());
                return new PaymentDtos.CallbackAckResponse(
                        verified.callbackEventId(), verified.bizNo(), false, result.outcome().name());
            }
            return new PaymentDtos.CallbackAckResponse(
                    verified.callbackEventId(), verified.bizNo(), false, "IGNORED_NON_TERMINAL");
        }

        if ("SUCCEEDED".equalsIgnoreCase(verified.outcome())) {
            txService.confirmChannelRefundSucceeded(
                    verified.bizNo(),
                    verified.channel(),
                    verified.merchantId(),
                    verified.channelTradeNo(),
                    verified.amount(),
                    verified.currency(),
                    verified.occurredAt(),
                    verified.callbackEventId());
            return new PaymentDtos.CallbackAckResponse(
                    verified.callbackEventId(), verified.bizNo(), false, "REFUND_CONFIRMED");
        }
        return new PaymentDtos.CallbackAckResponse(
                verified.callbackEventId(), verified.bizNo(), false, "IGNORED_NON_TERMINAL");
    }

    /**
     * Unified expiry close entrypoint shared by delay MQ consumer and scheduled scanner.
     * Orders without an active channel payment request use the direct local expiry close path.
     */
    public OrderCloseResult closeExpiredOrderWithChannelCheck(String orderNo) {
        TradeOrderEntity order = orderMapper.findByOrderNo(orderNo);
        if (order == null) {
            return new OrderCloseResult(orderNo, OrderCloseOutcome.NOT_FOUND, null);
        }
        OrderStatus status = OrderStatus.valueOf(order.getStatus());
        if (status == OrderStatus.CLOSED) {
            return new OrderCloseResult(orderNo, OrderCloseOutcome.ALREADY_CLOSED, OrderStatus.CLOSED);
        }
        if (status == OrderStatus.PAID || status == OrderStatus.SHIPPED || status == OrderStatus.COMPLETED) {
            return new OrderCloseResult(orderNo, OrderCloseOutcome.ALREADY_PAID, status);
        }
        Instant now = now();
        if (order.getExpireAt().toInstant(ZoneOffset.UTC).isAfter(now)) {
            return new OrderCloseResult(orderNo, OrderCloseOutcome.NOT_EXPIRED, OrderStatus.PENDING_PAYMENT);
        }

        PaymentRecordEntity payment = paymentRecordMapper.findByOrderNo(orderNo);
        if (payment == null || payment.isMockChannel()) {
            return orderExpiryService.closeExpiredOrder(orderNo);
        }
        if (!channelRegistry.supports(payment.getChannel())) {
            txService.markPaymentVerifying(payment.getPaymentNo(), "Payment channel unavailable", now.plusSeconds(30));
            return new OrderCloseResult(orderNo, OrderCloseOutcome.PENDING_VERIFICATION, OrderStatus.PENDING_PAYMENT);
        }

        PaymentStatus payStatus = PaymentStatus.valueOf(payment.getStatus());
        if (payStatus == PaymentStatus.SUCCEEDED) {
            return new OrderCloseResult(orderNo, OrderCloseOutcome.ALREADY_PAID, OrderStatus.PAID);
        }
        if (payStatus == PaymentStatus.CLOSED || payStatus == PaymentStatus.FAILED) {
            return txService.markPaymentClosedAndCloseOrder(orderNo, payment.getPaymentNo(), "TIMEOUT");
        }

        // Channel payment is PENDING or VERIFYING -> query channel OUTSIDE DB transaction first!
        PaymentChannelPort channel = channelRegistry.getRequired(payment.getChannel());
        ChannelPaymentResult queryResult;
        try {
            queryResult = channel.queryPayment(new ChannelQueryPaymentRequest(
                    payment.getPaymentNo(), orderNo, payment.getChannelTradeNo()));
        } catch (Exception ex) {
            txService.markPaymentVerifying(payment.getPaymentNo(),
                    "Expiry query exception: " + ex.getMessage(), now.plusSeconds(30));
            return new OrderCloseResult(orderNo, OrderCloseOutcome.PENDING_VERIFICATION, OrderStatus.PENDING_PAYMENT);
        }

        if (queryResult.outcome() == ChannelPaymentOutcome.SUCCEEDED) {
            txService.confirmPaymentSucceeded(
                    payment.getPaymentNo(),
                    channel.channelCode(),
                    channel.merchantId(),
                    queryResult.channelTradeNo(),
                    queryResult.amount() == null ? payment.getAmount() : queryResult.amount(),
                    queryResult.currency() == null ? payment.getCurrency() : queryResult.currency(),
                    queryResult.paidAt(),
                    null);
            return new OrderCloseResult(orderNo, OrderCloseOutcome.ALREADY_PAID, OrderStatus.PAID);
        }
        if (queryResult.outcome() == ChannelPaymentOutcome.UNKNOWN) {
            txService.markPaymentVerifying(payment.getPaymentNo(),
                    queryResult.failureReason(), now.plusSeconds(30));
            return new OrderCloseResult(orderNo, OrderCloseOutcome.PENDING_VERIFICATION, OrderStatus.PENDING_PAYMENT);
        }
        if (queryResult.outcome() == ChannelPaymentOutcome.CLOSED || queryResult.outcome() == ChannelPaymentOutcome.FAILED) {
            return txService.markPaymentClosedAndCloseOrder(orderNo, payment.getPaymentNo(), "TIMEOUT");
        }

        // Still PENDING at channel -> request channel close OUTSIDE DB transaction!
        ChannelCloseResult closeResult;
        try {
            closeResult = channel.closePayment(new ChannelClosePaymentRequest(
                    payment.getPaymentNo(), orderNo, payment.getChannelTradeNo()));
        } catch (Exception ex) {
            txService.markPaymentVerifying(payment.getPaymentNo(),
                    "Expiry close exception: " + ex.getMessage(), now.plusSeconds(30));
            return new OrderCloseResult(orderNo, OrderCloseOutcome.PENDING_VERIFICATION, OrderStatus.PENDING_PAYMENT);
        }

        if (closeResult.outcome() == ChannelCloseOutcome.CLOSED) {
            return txService.markPaymentClosedAndCloseOrder(orderNo, payment.getPaymentNo(), "TIMEOUT");
        }
        if (closeResult.outcome() == ChannelCloseOutcome.ALREADY_PAID) {
            txService.confirmPaymentSucceeded(
                    payment.getPaymentNo(),
                    channel.channelCode(),
                    channel.merchantId(),
                    closeResult.channelTradeNo(),
                    payment.getAmount(),
                    payment.getCurrency(),
                    closeResult.paidAt(),
                    null);
            return new OrderCloseResult(orderNo, OrderCloseOutcome.ALREADY_PAID, OrderStatus.PAID);
        }
        txService.markPaymentVerifying(payment.getPaymentNo(),
                closeResult.failureReason(), now.plusSeconds(30));
        return new OrderCloseResult(orderNo, OrderCloseOutcome.PENDING_VERIFICATION, OrderStatus.PENDING_PAYMENT);
    }

    // ---- Channel refund orchestration ----

    public RefundExecutionResult executeChannelRefund(String orderNo, String aftersaleNo) {
        PaymentTxService.PreparedRefund prepared = txService.prepareChannelRefund(orderNo, aftersaleNo);
        RefundRecordEntity record = prepared.refund();
        if (prepared.alreadySucceeded()) {
            return new RefundExecutionResult(
                    record.getRefundNo(), record.getAftersaleNo(), record.getOrderNo(), record.getPaymentNo(),
                    record.getAmount(), record.getCurrency(), RefundRecordStatus.SUCCEEDED,
                    prepared.orderStatus(), RefundStatus.REFUNDED, false, null,
                    record.getRefundedAt() == null ? null : record.getRefundedAt().toInstant(ZoneOffset.UTC));
        }

        PaymentChannelPort channel = channelRegistry.getRequired(record.getChannel());
        ChannelRefundResult channelResult;
        try {
            if (RefundRecordStatus.VERIFYING.name().equals(record.getStatus())) {
                channelResult = channel.queryRefund(new ChannelQueryRefundRequest(
                        record.getRefundNo(), record.getPaymentNo(), record.getChannelRefundNo()));
            } else {
                channelResult = channel.createRefund(new ChannelCreateRefundRequest(
                        record.getRefundNo(),
                        record.getAftersaleNo(),
                        record.getOrderNo(),
                        record.getPaymentNo(),
                        prepared.payment().getChannelTradeNo(),
                        record.getAmount(),
                        prepared.payment().getAmount(),
                        record.getCurrency()));
            }
        } catch (Exception ex) {
            return txService.markRefundVerifying(record.getRefundNo(), record.getChannelRefundNo(),
                    "Channel refund exception: " + ex.getMessage(), now().plusSeconds(30));
        }

        return applyChannelRefundResult(record, channel, channelResult);
    }

    public RefundExecutionResult queryAndReconcileRefund(String aftersaleNo) {
        RefundRecordEntity record = refundRecordMapper.findByAftersaleNo(aftersaleNo);
        if (record == null) {
            throw TradeException.notFound("REFUND_NOT_FOUND", "Refund not found for aftersale: " + aftersaleNo);
        }
        if (RefundRecordStatus.SUCCEEDED.name().equals(record.getStatus())) {
            return txService.confirmChannelRefundSucceeded(record.getRefundNo(), record.getChannel(),
                    record.getMerchantId(), record.getChannelRefundNo(), record.getAmount(), record.getCurrency(),
                    record.getRefundedAt() == null ? null : record.getRefundedAt().toInstant(ZoneOffset.UTC), null);
        }
        PaymentChannelPort channel = channelRegistry.getRequired(record.getChannel());
        ChannelRefundResult queryResult;
        try {
            queryResult = channel.queryRefund(new ChannelQueryRefundRequest(
                    record.getRefundNo(), record.getPaymentNo(), record.getChannelRefundNo()));
        } catch (Exception ex) {
            return txService.markRefundVerifying(record.getRefundNo(), record.getChannelRefundNo(),
                    "Channel refund query exception: " + ex.getMessage(), now().plusSeconds(30));
        }
        return applyChannelRefundResult(record, channel, queryResult);
    }

    private RefundExecutionResult applyChannelRefundResult(RefundRecordEntity record,
                                                           PaymentChannelPort channel,
                                                           ChannelRefundResult channelResult) {
        if (channelResult.outcome() == ChannelRefundOutcome.SUCCEEDED) {
            return txService.confirmChannelRefundSucceeded(
                    record.getRefundNo(),
                    channel.channelCode(),
                    channel.merchantId(),
                    channelResult.channelRefundNo(),
                    channelResult.amount() == null ? record.getAmount() : channelResult.amount(),
                    channelResult.currency() == null ? record.getCurrency() : channelResult.currency(),
                    channelResult.refundedAt(),
                    null);
        }
        if (channelResult.outcome() == ChannelRefundOutcome.FAILED) {
            return txService.markRefundFailed(record.getRefundNo(), channelResult.failureReason());
        }
        return txService.markRefundVerifying(
                record.getRefundNo(),
                channelResult.channelRefundNo(),
                channelResult.failureReason() == null ? "Refund outcome pending verification" : channelResult.failureReason(),
                now().plusSeconds(30));
    }

    private PaymentDtos.PaymentResponse queryAndReconcilePayment(PaymentRecordEntity payment, PaymentChannelPort channel) {
        ChannelPaymentResult result;
        try {
            result = channel.queryPayment(new ChannelQueryPaymentRequest(
                    payment.getPaymentNo(), payment.getOrderNo(), payment.getChannelTradeNo()));
        } catch (Exception ex) {
            PaymentRecordEntity verifying = txService.markPaymentVerifying(
                    payment.getPaymentNo(), "Channel query exception: " + ex.getMessage(), now().plusSeconds(30));
            TradeOrderEntity order = orderMapper.findByOrderNo(payment.getOrderNo());
            return toResponse(verifying, OrderStatus.valueOf(order.getStatus()));
        }

        if (result.outcome() == ChannelPaymentOutcome.SUCCEEDED) {
            PaymentTxService.PaymentConfirmResult confirmed = txService.confirmPaymentSucceeded(
                    payment.getPaymentNo(),
                    channel.channelCode(),
                    channel.merchantId(),
                    result.channelTradeNo(),
                    result.amount() == null ? payment.getAmount() : result.amount(),
                    result.currency() == null ? payment.getCurrency() : result.currency(),
                    result.paidAt(),
                    null);
            return toResponse(confirmed.payment(), confirmed.orderStatus());
        }
        if (result.outcome() == ChannelPaymentOutcome.CLOSED) {
            OrderCloseResult closeRes = txService.markPaymentClosedAndCloseOrder(
                    payment.getOrderNo(), payment.getPaymentNo(), "CHANNEL_CLOSED");
            PaymentRecordEntity refreshed = paymentRecordMapper.findByPaymentNo(payment.getPaymentNo());
            return toResponse(refreshed, closeRes.currentStatus());
        }
        if (result.outcome() == ChannelPaymentOutcome.UNKNOWN) {
            PaymentRecordEntity verifying = txService.markPaymentVerifying(
                    payment.getPaymentNo(), result.failureReason(), now().plusSeconds(30));
            TradeOrderEntity order = orderMapper.findByOrderNo(payment.getOrderNo());
            return toResponse(verifying, OrderStatus.valueOf(order.getStatus()));
        }
        PaymentRecordEntity updated = txService.recordChannelCreationResult(payment.getPaymentNo(), result);
        TradeOrderEntity order = orderMapper.findByOrderNo(payment.getOrderNo());
        return toResponse(updated, OrderStatus.valueOf(order.getStatus()));
    }

    private static PaymentDtos.PaymentResponse toResponse(PaymentRecordEntity p, OrderStatus orderStatus) {
        return new PaymentDtos.PaymentResponse(
                p == null ? null : p.getPaymentNo(),
                p == null ? null : p.getOrderNo(),
                orderStatus,
                p == null ? null : PaymentStatus.valueOf(p.getStatus()),
                p == null ? null : p.getChannel(),
                p == null ? null : p.getMerchantId(),
                p == null ? null : p.getProductCode(),
                p == null ? null : p.getChannelTradeNo(),
                p == null ? null : p.getPayUrl(),
                p == null ? null : p.getCurrency(),
                p == null ? 0L : p.getAmount(),
                p == null || p.getPaidAt() == null ? null : p.getPaidAt().toInstant(ZoneOffset.UTC),
                p == null || p.getNextVerifyAt() == null ? null : p.getNextVerifyAt().toInstant(ZoneOffset.UTC),
                p == null ? null : p.getFailureReason());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }
}
