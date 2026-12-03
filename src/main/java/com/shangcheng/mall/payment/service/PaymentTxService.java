package com.shangcheng.mall.payment.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.shangcheng.mall.aftersale.service.AftersaleService;
import com.shangcheng.mall.coupon.api.CouponTradeService;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.inventory.api.SkuQuantity;
import com.shangcheng.mall.inventory.domain.InventoryActionType;
import com.shangcheng.mall.order.api.OrderCloseOutcome;
import com.shangcheng.mall.order.api.OrderCloseResult;
import com.shangcheng.mall.order.api.RefundExecutionResult;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.RefundStatus;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import com.shangcheng.mall.order.domain.TradeOrderItemEntity;
import com.shangcheng.mall.order.mapper.TradeOrderItemMapper;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.order.port.OrderOutboxPort;
import com.shangcheng.mall.order.port.OrderPaidOutboxCommand;
import com.shangcheng.mall.order.port.OrderRefundedOutboxCommand;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelPaymentOutcome;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelPaymentResult;
import com.shangcheng.mall.payment.domain.PaymentRecordEntity;
import com.shangcheng.mall.payment.domain.PaymentStatus;
import com.shangcheng.mall.payment.domain.RefundRecordEntity;
import com.shangcheng.mall.payment.domain.RefundRecordStatus;
import com.shangcheng.mall.payment.mapper.PaymentCallbackEventMapper;
import com.shangcheng.mall.payment.mapper.PaymentRecordMapper;
import com.shangcheng.mall.payment.mapper.RefundRecordMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pure local database transaction layer for payment, order close, and refund confirmation.
 * Never performs external channel I/O inside any method.
 */
@Service
public class PaymentTxService {

    public static final String CHANNEL_ZERO_PAY = "ZERO_PAY";
    public static final String MERCHANT_ZERO_PAY = "LOCAL_ZERO_PAY";
    public static final String PRODUCT_ZERO_PAY = "ZERO_PAY";
    private static final String CLOSE_REASON_TIMEOUT = "TIMEOUT";

    private static final DateTimeFormatter NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS")
            .withZone(ZoneOffset.UTC);

    private final TradeOrderMapper orderMapper;
    private final AftersaleService aftersaleService;
    private final TradeOrderItemMapper orderItemMapper;
    private final PaymentRecordMapper paymentRecordMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final PaymentCallbackEventMapper callbackEventMapper;
    private final PaymentExceptionTxService exceptionTxService;
    private final InventoryApplicationService inventoryService;
    private final CouponTradeService couponTradeService;
    private final OrderOutboxPort outboxPort;
    private final Clock clock;

    public PaymentTxService(TradeOrderMapper orderMapper,
                            TradeOrderItemMapper orderItemMapper,
                            AftersaleService aftersaleService,
                            PaymentRecordMapper paymentRecordMapper,
                            RefundRecordMapper refundRecordMapper,
                            PaymentCallbackEventMapper callbackEventMapper,
                            PaymentExceptionTxService exceptionTxService,
                            InventoryApplicationService inventoryService,
                            CouponTradeService couponTradeService,
                            OrderOutboxPort outboxPort,
                            Clock clock) {
        this.orderMapper = orderMapper;
        this.aftersaleService = aftersaleService;
        this.orderItemMapper = orderItemMapper;
        this.paymentRecordMapper = paymentRecordMapper;
        this.refundRecordMapper = refundRecordMapper;
        this.callbackEventMapper = callbackEventMapper;
        this.exceptionTxService = exceptionTxService;
        this.inventoryService = inventoryService;
        this.couponTradeService = couponTradeService;
        this.outboxPort = outboxPort;
        this.clock = clock;
    }

    public record PreparedPayment(
            PaymentRecordEntity payment,
            OrderStatus orderStatus,
            Instant expireAt,
            boolean needsChannelCreate,
            boolean needsChannelQuery) {
    }

    public enum PaymentConfirmOutcome {
        CONFIRMED,
        ALREADY_CONFIRMED,
        PAID_AFTER_CLOSED
    }

    public record PaymentConfirmResult(
            PaymentConfirmOutcome outcome,
            PaymentRecordEntity payment,
            OrderStatus orderStatus) {
    }

    public record PreparedRefund(
            RefundRecordEntity refund,
            PaymentRecordEntity payment,
            OrderStatus orderStatus,
            boolean alreadySucceeded) {
    }

    @Transactional
    public PreparedPayment preparePaymentRequest(long userId,
                                                 String orderNo,
                                                 String channel,
                                                 String merchantId,
                                                 String productCode) {
        Instant now = now();
        LocalDateTime nowUtc = toUtc(now);

        TradeOrderEntity order = orderMapper.findByOrderNoForUpdate(orderNo);
        if (order == null) {
            throw TradeException.notFound("ORDER_NOT_FOUND", "Order not found: " + orderNo);
        }
        if (order.getUserId() != userId) {
            throw TradeException.forbidden("ORDER_FORBIDDEN", "Access denied to order: " + orderNo);
        }

        OrderStatus orderStatus = OrderStatus.valueOf(order.getStatus());
        PaymentRecordEntity existing = paymentRecordMapper.findByOrderNoForUpdate(orderNo);

        if (orderStatus == OrderStatus.PAID || orderStatus == OrderStatus.SHIPPED || orderStatus == OrderStatus.COMPLETED) {
            return new PreparedPayment(existing, orderStatus, toInstant(order.getExpireAt()), false, false);
        }
        if (orderStatus == OrderStatus.CLOSED) {
            throw TradeException.conflict("ORDER_CLOSED", "Order is already closed: " + orderNo);
        }

        // Zero-pay order: confirm locally without calling any external payment channel.
        if (order.getPayAmount() == 0L) {
            if (!order.getExpireAt().isAfter(nowUtc)) {
                throw TradeException.conflict("ORDER_EXPIRED", "Order has expired and cannot be paid: " + orderNo);
            }
            PaymentRecordEntity zeroPay = existing;
            if (zeroPay == null) {
                zeroPay = new PaymentRecordEntity();
                zeroPay.setPaymentNo(generateNo("PAY", now));
                zeroPay.setOrderNo(orderNo);
                zeroPay.setUserId(userId);
                zeroPay.setChannel(CHANNEL_ZERO_PAY);
                zeroPay.setMerchantId(MERCHANT_ZERO_PAY);
                zeroPay.setProductCode(PRODUCT_ZERO_PAY);
                zeroPay.setAmount(0L);
                zeroPay.setCurrency(order.getCurrency());
                zeroPay.setStatus(PaymentStatus.SUCCEEDED.name());
                zeroPay.setPaidAt(nowUtc);
                zeroPay.setCreatedAt(nowUtc);
                zeroPay.setUpdatedAt(nowUtc);
                paymentRecordMapper.insert(zeroPay);
            } else {
                zeroPay.setStatus(PaymentStatus.SUCCEEDED.name());
                zeroPay.setPaidAt(nowUtc);
                zeroPay.setUpdatedAt(nowUtc);
                paymentRecordMapper.updateById(zeroPay);
            }
            int updated = orderMapper.markPaidIfPending(orderNo, nowUtc, nowUtc);
            if (updated != 1) {
                throw TradeException.conflict("ORDER_PAY_CONFLICT", "Failed to confirm zero-pay order: " + orderNo);
            }
            settleInventoryCouponAndOutbox(order, now);
            return new PreparedPayment(zeroPay, OrderStatus.PAID, toInstant(order.getExpireAt()), false, false);
        }

        if (existing != null) {
            PaymentStatus existingStatus = PaymentStatus.valueOf(existing.getStatus());
            if (existingStatus == PaymentStatus.SUCCEEDED) {
                return new PreparedPayment(existing, orderStatus, toInstant(order.getExpireAt()), false, false);
            }
            if (existingStatus == PaymentStatus.CLOSED) {
                throw TradeException.conflict("PAYMENT_CLOSED", "Payment request is already closed: " + existing.getPaymentNo());
            }
            if (!order.getExpireAt().isAfter(nowUtc)) {
                throw TradeException.conflict("ORDER_EXPIRED", "Order has expired and cannot initiate new payment: " + orderNo);
            }
            if (existingStatus == PaymentStatus.VERIFYING) {
                return new PreparedPayment(existing, orderStatus, toInstant(order.getExpireAt()), false, true);
            }
            if (existingStatus == PaymentStatus.PENDING && existing.getPayUrl() != null && !existing.getPayUrl().isBlank()) {
                return new PreparedPayment(existing, orderStatus, toInstant(order.getExpireAt()), false, false);
            }
            // PENDING without payUrl or FAILED -> reuse the exact same stable paymentNo.
            existing.setStatus(PaymentStatus.PENDING.name());
            existing.setFailureReason(null);
            existing.setUpdatedAt(nowUtc);
            paymentRecordMapper.updateById(existing);
            return new PreparedPayment(existing, orderStatus, toInstant(order.getExpireAt()), true, false);
        }

        if (!order.getExpireAt().isAfter(nowUtc)) {
            throw TradeException.conflict("ORDER_EXPIRED", "Order has expired and cannot be paid: " + orderNo);
        }

        if (channel == null) {
            throw new TradeException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_CHANNEL_UNAVAILABLE",
                    "No payment channel is configured");
        }

        PaymentRecordEntity created = new PaymentRecordEntity();
        created.setPaymentNo(generateNo("PAY", now));
        created.setOrderNo(orderNo);
        created.setUserId(userId);
        created.setChannel(channel);
        created.setMerchantId(merchantId);
        created.setProductCode(productCode);
        created.setAmount(order.getPayAmount());
        created.setCurrency(order.getCurrency());
        created.setStatus(PaymentStatus.PENDING.name());
        created.setCreatedAt(nowUtc);
        created.setUpdatedAt(nowUtc);
        paymentRecordMapper.insert(created);
        return new PreparedPayment(created, orderStatus, toInstant(order.getExpireAt()), true, false);
    }

    @Transactional
    public PaymentRecordEntity recordChannelCreationResult(String paymentNo, ChannelPaymentResult result) {
        Instant now = now();
        LocalDateTime nowUtc = toUtc(now);
        PaymentRecordEntity payment = paymentRecordMapper.findByPaymentNoForUpdate(paymentNo);
        if (payment == null) {
            throw TradeException.notFound("PAYMENT_NOT_FOUND", "Payment not found: " + paymentNo);
        }
        PaymentStatus current = PaymentStatus.valueOf(payment.getStatus());
        if (current == PaymentStatus.SUCCEEDED || current == PaymentStatus.CLOSED) {
            return payment;
        }
        if (result.channelTradeNo() != null && !result.channelTradeNo().isBlank()) {
            payment.setChannelTradeNo(result.channelTradeNo());
        }
        if (result.payUrl() != null && !result.payUrl().isBlank()) {
            payment.setPayUrl(result.payUrl());
        }
        if (result.outcome() == ChannelPaymentOutcome.PENDING) {
            payment.setStatus(PaymentStatus.PENDING.name());
            payment.setFailureReason(null);
            payment.setNextVerifyAt(null);
        } else if (result.outcome() == ChannelPaymentOutcome.FAILED) {
            payment.setStatus(PaymentStatus.FAILED.name());
            payment.setFailureReason(truncate(result.failureReason(), 500));
            payment.setNextVerifyAt(null);
        } else {
            payment.setStatus(PaymentStatus.VERIFYING.name());
            payment.setFailureReason(truncate(result.failureReason(), 500));
            payment.setNextVerifyAt(toUtc(now.plusSeconds(30)));
        }
        payment.setUpdatedAt(nowUtc);
        paymentRecordMapper.updateById(payment);
        return payment;
    }

    @Transactional
    public PaymentRecordEntity markPaymentVerifying(String paymentNo, String reason, Instant nextVerifyAt) {
        Instant now = now();
        LocalDateTime nowUtc = toUtc(now);
        PaymentRecordEntity payment = paymentRecordMapper.findByPaymentNoForUpdate(paymentNo);
        if (payment == null) {
            throw TradeException.notFound("PAYMENT_NOT_FOUND", "Payment not found: " + paymentNo);
        }
        PaymentStatus current = PaymentStatus.valueOf(payment.getStatus());
        if (current == PaymentStatus.SUCCEEDED || current == PaymentStatus.CLOSED) {
            return payment;
        }
        payment.setStatus(PaymentStatus.VERIFYING.name());
        payment.setFailureReason(truncate(reason, 500));
        payment.setNextVerifyAt(toUtc(nextVerifyAt == null ? now.plusSeconds(30) : nextVerifyAt));
        payment.setUpdatedAt(nowUtc);
        paymentRecordMapper.updateById(payment);
        return payment;
    }

    /**
     * Unified payment confirmation entrypoint for callbacks, active queries, expiry checks, and reconciliation.
     */
    @Transactional
    public PaymentConfirmResult confirmPaymentSucceeded(String paymentNo,
                                                        String channel,
                                                        String merchantId,
                                                        String channelTradeNo,
                                                        long amount,
                                                        String currency,
                                                        Instant paidAt,
                                                        String callbackEventId) {
        Instant now = now();
        LocalDateTime nowUtc = toUtc(now);
        Instant effectivePaidAt = (paidAt == null ? now : paidAt).truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime paidAtUtc = toUtc(effectivePaidAt);

        PaymentRecordEntity payment = paymentRecordMapper.findByPaymentNo(paymentNo);
        if (payment == null) {
            exceptionTxService.recordException("PAYMENT", "UNKNOWN", paymentNo, channel, merchantId,
                    channelTradeNo, "PAYMENT_NOT_FOUND", "Payment record not found", null);
            throw TradeException.notFound("PAYMENT_NOT_FOUND", "Payment not found: " + paymentNo);
        }

        // Lock trade_order first to maintain global lock order: trade_order -> payment_record -> inventory -> coupon
        TradeOrderEntity order = orderMapper.findByOrderNoForUpdate(payment.getOrderNo());
        payment = paymentRecordMapper.findByPaymentNoForUpdate(paymentNo);

        if (!payment.getChannel().equals(channel) || !payment.getMerchantId().equals(merchantId)) {
            exceptionTxService.recordException("PAYMENT", order.getOrderNo(), paymentNo, channel, merchantId,
                    channelTradeNo, "MERCHANT_OR_CHANNEL_MISMATCH",
                    "Expected " + payment.getChannel() + "/" + payment.getMerchantId(), null);
            throw TradeException.conflict("MERCHANT_OR_CHANNEL_MISMATCH",
                    "Payment channel or merchant mismatch for paymentNo=" + paymentNo);
        }
        if (payment.getAmount() != amount || order.getPayAmount() != amount) {
            exceptionTxService.recordException("PAYMENT", order.getOrderNo(), paymentNo, channel, merchantId,
                    channelTradeNo, "AMOUNT_MISMATCH",
                    "Expected amount=" + payment.getAmount() + ", actual=" + amount, null);
            throw TradeException.conflict("AMOUNT_MISMATCH",
                    "Payment amount mismatch for paymentNo=" + paymentNo);
        }
        if (!payment.getCurrency().equalsIgnoreCase(currency) || !order.getCurrency().equalsIgnoreCase(currency)) {
            exceptionTxService.recordException("PAYMENT", order.getOrderNo(), paymentNo, channel, merchantId,
                    channelTradeNo, "CURRENCY_MISMATCH",
                    "Expected currency=" + payment.getCurrency() + ", actual=" + currency, null);
            throw TradeException.conflict("CURRENCY_MISMATCH",
                    "Payment currency mismatch for paymentNo=" + paymentNo);
        }
        if (payment.getChannelTradeNo() != null && channelTradeNo != null
                && !payment.getChannelTradeNo().equals(channelTradeNo)) {
            exceptionTxService.recordException("PAYMENT", order.getOrderNo(), paymentNo, channel, merchantId,
                    channelTradeNo, "CHANNEL_TRADE_NO_MISMATCH",
                    "Expected channelTradeNo=" + payment.getChannelTradeNo() + ", actual=" + channelTradeNo, null);
            throw TradeException.conflict("CHANNEL_TRADE_NO_MISMATCH",
                    "Channel trade number mismatch for paymentNo=" + paymentNo);
        }

        OrderStatus orderStatus = OrderStatus.valueOf(order.getStatus());
        if (orderStatus == OrderStatus.PAID || orderStatus == OrderStatus.SHIPPED || orderStatus == OrderStatus.COMPLETED) {
            recordCallbackIfPresent(channel, merchantId, callbackEventId, "PAYMENT", paymentNo,
                    channelTradeNo, "IGNORED", nowUtc);
            return new PaymentConfirmResult(PaymentConfirmOutcome.ALREADY_CONFIRMED, payment, orderStatus);
        }

        if (orderStatus == OrderStatus.CLOSED) {
            exceptionTxService.recordException("PAYMENT", order.getOrderNo(), paymentNo, channel, merchantId,
                    channelTradeNo, "PAID_AFTER_CLOSED",
                    "Verified channel payment succeeded after local order was already CLOSED", now.plusSeconds(300));
            recordCallbackIfPresent(channel, merchantId, callbackEventId, "PAYMENT", paymentNo,
                    channelTradeNo, "EXCEPTION", nowUtc);
            return new PaymentConfirmResult(PaymentConfirmOutcome.PAID_AFTER_CLOSED, payment, OrderStatus.CLOSED);
        }

        // Order is still PENDING_PAYMENT (inventory still reserved): confirm atomically!
        int updated = orderMapper.markPaidIfPending(order.getOrderNo(), paidAtUtc, nowUtc);
        if (updated != 1) {
            throw TradeException.conflict("ORDER_PAY_CONFLICT",
                    "Order could not transition to PAID: " + order.getOrderNo());
        }
        if (channelTradeNo != null && !channelTradeNo.isBlank()) {
            payment.setChannelTradeNo(channelTradeNo);
        }
        payment.setStatus(PaymentStatus.SUCCEEDED.name());
        payment.setFailureReason(null);
        payment.setNextVerifyAt(null);
        payment.setPaidAt(paidAtUtc);
        payment.setUpdatedAt(nowUtc);
        paymentRecordMapper.updateById(payment);

        settleInventoryCouponAndOutbox(order, effectivePaidAt);
        recordCallbackIfPresent(channel, merchantId, callbackEventId, "PAYMENT", paymentNo,
                payment.getChannelTradeNo(), "PROCESSED", nowUtc);

        return new PaymentConfirmResult(PaymentConfirmOutcome.CONFIRMED, payment, OrderStatus.PAID);
    }

    @Transactional
    public OrderCloseResult markPaymentClosedAndCloseOrder(String orderNo, String paymentNo, String closeReason) {
        Instant now = now();
        LocalDateTime nowUtc = toUtc(now);
        String reason = (closeReason == null || closeReason.isBlank()) ? CLOSE_REASON_TIMEOUT : closeReason;

        TradeOrderEntity order = orderMapper.findByOrderNoForUpdate(orderNo);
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
        if (order.getExpireAt().isAfter(nowUtc)) {
            return new OrderCloseResult(orderNo, OrderCloseOutcome.NOT_EXPIRED, OrderStatus.PENDING_PAYMENT);
        }

        int updated = orderMapper.markClosedIfPendingAndExpired(orderNo, reason, nowUtc);
        if (updated != 1) {
            TradeOrderEntity refreshed = orderMapper.findByOrderNo(orderNo);
            OrderStatus refreshedStatus = OrderStatus.valueOf(refreshed.getStatus());
            return new OrderCloseResult(orderNo,
                    refreshedStatus == OrderStatus.CLOSED ? OrderCloseOutcome.ALREADY_CLOSED : OrderCloseOutcome.ALREADY_PAID,
                    refreshedStatus);
        }

        if (paymentNo != null) {
            PaymentRecordEntity payment = paymentRecordMapper.findByPaymentNoForUpdate(paymentNo);
            if (payment != null && !PaymentStatus.SUCCEEDED.name().equals(payment.getStatus())) {
                payment.setStatus(PaymentStatus.CLOSED.name());
                payment.setClosedAt(nowUtc);
                payment.setNextVerifyAt(null);
                payment.setUpdatedAt(nowUtc);
                paymentRecordMapper.updateById(payment);
            }
        }

        List<TradeOrderItemEntity> items = orderItemMapper.findByOrderNoOrderBySkuId(orderNo);
        List<SkuQuantity> skuQuantities = items.stream()
                .map(i -> new SkuQuantity(i.getSkuId(), i.getQuantity()))
                .toList();
        inventoryService.releaseForOrder(orderNo, skuQuantities, now);
        couponTradeService.releaseLockedForOrder(orderNo, now);
        return new OrderCloseResult(orderNo, OrderCloseOutcome.CLOSED, OrderStatus.CLOSED);
    }

    // ---- Channel refund local transactions ----

    @Transactional
    public PreparedRefund prepareChannelRefund(String orderNo, String aftersaleNo) {
        Instant now = now();
        LocalDateTime nowUtc = toUtc(now);

        TradeOrderEntity order = orderMapper.findByOrderNoForUpdate(orderNo);
        if (order == null) {
            throw TradeException.notFound("ORDER_NOT_FOUND", "Order not found: " + orderNo);
        }
        OrderStatus orderStatus = OrderStatus.valueOf(order.getStatus());
        RefundStatus refundStatus = order.getRefundStatus() == null
                ? RefundStatus.NONE
                : RefundStatus.valueOf(order.getRefundStatus());

        RefundRecordEntity existing = refundRecordMapper.findByAftersaleNoForUpdate(aftersaleNo);
        PaymentRecordEntity payment = paymentRecordMapper.findByOrderNo(orderNo);
        if (existing != null && RefundRecordStatus.SUCCEEDED.name().equals(existing.getStatus())) {
            aftersaleService.confirmChannelRefund(orderNo, aftersaleNo, existing.getRefundNo(),
                    toInstant(existing.getRefundedAt()));
            return new PreparedRefund(existing, payment, orderStatus, true);
        }
        if (refundStatus == RefundStatus.REFUNDED) {
            throw TradeException.conflict("ORDER_ALREADY_REFUNDED", "Order has already been refunded: " + orderNo);
        }
        if (!aftersaleNo.equals(order.getActiveAftersaleNo())) {
            throw TradeException.conflict("AFTERSALE_HOLD_REQUIRED", "Order is not held by aftersale: " + aftersaleNo);
        }
        if (orderStatus != OrderStatus.PAID && orderStatus != OrderStatus.COMPLETED) {
            throw TradeException.conflict("REFUND_ORDER_STATE_INVALID",
                    "Refund requires PAID or COMPLETED order, actual: " + orderStatus);
        }
        if (payment == null || !PaymentStatus.SUCCEEDED.name().equals(payment.getStatus())) {
            throw TradeException.conflict("PAYMENT_NOT_FOUND", "Succeeded payment record not found for order: " + orderNo);
        }
        if (orderStatus == OrderStatus.COMPLETED
                && !inventoryService.hasAftersaleRestock(aftersaleNo, InventoryActionType.RETURN_RESTOCK)) {
            throw TradeException.conflict("RETURN_NOT_ACCEPTED",
                    "Completed order requires return acceptance restock before refund: " + aftersaleNo);
        }

        aftersaleService.requireChannelRefundPending(orderNo, aftersaleNo);
        long refundAmount = order.getPayAmount();
        if (refundAmount <= 0 || refundAmount > payment.getAmount()) {
            throw TradeException.conflict("INVALID_REFUND_AMOUNT",
                    "Refund amount invalid for order: " + orderNo);
        }

        RefundRecordEntity record = existing;
        if (record == null) {
            record = new RefundRecordEntity();
            record.setRefundNo(generateNo("RFD", now));
            record.setAftersaleNo(aftersaleNo);
            record.setOrderNo(orderNo);
            record.setPaymentNo(payment.getPaymentNo());
            record.setUserId(order.getUserId());
            record.setChannel(payment.getChannel());
            record.setMerchantId(payment.getMerchantId());
            record.setAmount(refundAmount);
            record.setCurrency(order.getCurrency());
            record.setStatus(RefundRecordStatus.PENDING.name());
            record.setCreatedAt(nowUtc);
            record.setUpdatedAt(nowUtc);
            refundRecordMapper.insert(record);
        }
        orderMapper.markRefundPending(orderNo, aftersaleNo, nowUtc);
        return new PreparedRefund(record, payment, orderStatus, false);
    }

    @Transactional
    public RefundExecutionResult confirmChannelRefundSucceeded(String refundNo,
                                                               String channel,
                                                               String merchantId,
                                                               String channelRefundNo,
                                                               long amount,
                                                               String currency,
                                                               Instant refundedAt,
                                                               String callbackEventId) {
        Instant now = now();
        LocalDateTime nowUtc = toUtc(now);
        Instant effectiveRefundedAt = (refundedAt == null ? now : refundedAt).truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime refundedAtUtc = toUtc(effectiveRefundedAt);

        RefundRecordEntity record = refundRecordMapper.findByRefundNo(refundNo);
        if (record == null) {
            throw TradeException.notFound("REFUND_NOT_FOUND", "Refund not found: " + refundNo);
        }

        TradeOrderEntity order = orderMapper.findByOrderNoForUpdate(record.getOrderNo());
        record = refundRecordMapper.findByAftersaleNoForUpdate(record.getAftersaleNo());
        OrderStatus orderStatus = OrderStatus.valueOf(order.getStatus());

        if (!record.getChannel().equals(channel) || !record.getMerchantId().equals(merchantId)) {
            exceptionTxService.recordException("REFUND", order.getOrderNo(), refundNo, channel, merchantId,
                    channelRefundNo, "MERCHANT_OR_CHANNEL_MISMATCH",
                    "Expected " + record.getChannel() + "/" + record.getMerchantId(), null);
            throw TradeException.conflict("MERCHANT_OR_CHANNEL_MISMATCH",
                    "Refund channel or merchant mismatch for refundNo=" + refundNo);
        }
        if (record.getAmount() != amount || !record.getCurrency().equalsIgnoreCase(currency)) {
            exceptionTxService.recordException("REFUND", order.getOrderNo(), refundNo, channel, merchantId,
                    channelRefundNo, "AMOUNT_OR_CURRENCY_MISMATCH",
                    "Expected " + record.getAmount() + " " + record.getCurrency() + ", actual " + amount + " " + currency, null);
            throw TradeException.conflict("AMOUNT_OR_CURRENCY_MISMATCH",
                    "Refund amount or currency mismatch for refundNo=" + refundNo);
        }

        if (RefundRecordStatus.SUCCEEDED.name().equals(record.getStatus())) {
            aftersaleService.confirmChannelRefund(order.getOrderNo(), record.getAftersaleNo(), refundNo,
                    toInstant(record.getRefundedAt()));
            recordCallbackIfPresent(channel, merchantId, callbackEventId, "REFUND", refundNo,
                    channelRefundNo, "IGNORED", nowUtc);
            return new RefundExecutionResult(
                    record.getRefundNo(),
                    record.getAftersaleNo(),
                    record.getOrderNo(),
                    record.getPaymentNo(),
                    record.getAmount(),
                    record.getCurrency(),
                    RefundRecordStatus.SUCCEEDED,
                    orderStatus,
                    RefundStatus.REFUNDED,
                    false,
                    null,
                    toInstant(record.getRefundedAt()));
        }

        if (channelRefundNo != null && !channelRefundNo.isBlank()) {
            record.setChannelRefundNo(channelRefundNo);
        }
        record.setStatus(RefundRecordStatus.SUCCEEDED.name());
        record.setFailureReason(null);
        record.setNextVerifyAt(null);
        record.setRefundedAt(refundedAtUtc);
        record.setUpdatedAt(nowUtc);
        refundRecordMapper.updateById(record);

        int updatedOrder = orderMapper.markRefunded(order.getOrderNo(), record.getAftersaleNo(), record.getAmount(), nowUtc);
        if (updatedOrder != 1) {
            throw TradeException.conflict("ORDER_REFUND_STATE_CONFLICT",
                    "Failed to mark order as refunded: " + order.getOrderNo());
        }

        aftersaleService.confirmChannelRefund(order.getOrderNo(), record.getAftersaleNo(), refundNo, effectiveRefundedAt);

        boolean restocked = false;
        if (orderStatus == OrderStatus.PAID) {
            List<SkuQuantity> skuQuantities = orderItemMapper.findByOrderNoOrderBySkuId(order.getOrderNo()).stream()
                    .map(i -> new SkuQuantity(i.getSkuId(), i.getQuantity()))
                    .toList();
            restocked = inventoryService.restockForAftersale(
                    record.getAftersaleNo(), InventoryActionType.REFUND_RESTOCK, skuQuantities, effectiveRefundedAt);
        }

        outboxPort.saveOrderRefunded(new OrderRefundedOutboxCommand(
                "order-refunded-" + record.getAftersaleNo(),
                order.getOrderNo(),
                record.getAftersaleNo(),
                order.getUserId(),
                record.getAmount(),
                effectiveRefundedAt,
                now));
        recordCallbackIfPresent(channel, merchantId, callbackEventId, "REFUND", refundNo,
                record.getChannelRefundNo(), "PROCESSED", nowUtc);

        return new RefundExecutionResult(
                record.getRefundNo(),
                record.getAftersaleNo(),
                record.getOrderNo(),
                record.getPaymentNo(),
                record.getAmount(),
                record.getCurrency(),
                RefundRecordStatus.SUCCEEDED,
                orderStatus,
                RefundStatus.REFUNDED,
                restocked,
                null,
                effectiveRefundedAt);
    }

    @Transactional
    public RefundExecutionResult markRefundVerifying(String refundNo, String channelRefundNo, String reason, Instant nextVerifyAt) {
        Instant now = now();
        LocalDateTime nowUtc = toUtc(now);
        RefundRecordEntity record = refundRecordMapper.findByRefundNo(refundNo);
        if (record == null) {
            throw TradeException.notFound("REFUND_NOT_FOUND", "Refund not found: " + refundNo);
        }
        TradeOrderEntity order = orderMapper.findByOrderNoForUpdate(record.getOrderNo());
        record = refundRecordMapper.findByAftersaleNoForUpdate(record.getAftersaleNo());
        OrderStatus orderStatus = OrderStatus.valueOf(order.getStatus());

        if (RefundRecordStatus.SUCCEEDED.name().equals(record.getStatus())) {
            return new RefundExecutionResult(
                    record.getRefundNo(), record.getAftersaleNo(), record.getOrderNo(), record.getPaymentNo(),
                    record.getAmount(), record.getCurrency(), RefundRecordStatus.SUCCEEDED, orderStatus,
                    RefundStatus.REFUNDED, false, null, toInstant(record.getRefundedAt()));
        }
        if (channelRefundNo != null && !channelRefundNo.isBlank()) {
            record.setChannelRefundNo(channelRefundNo);
        }
        record.setStatus(RefundRecordStatus.VERIFYING.name());
        record.setFailureReason(truncate(reason, 500));
        record.setNextVerifyAt(toUtc(nextVerifyAt == null ? now.plusSeconds(30) : nextVerifyAt));
        record.setUpdatedAt(nowUtc);
        refundRecordMapper.updateById(record);

        return new RefundExecutionResult(
                record.getRefundNo(), record.getAftersaleNo(), record.getOrderNo(), record.getPaymentNo(),
                record.getAmount(), record.getCurrency(), RefundRecordStatus.VERIFYING, orderStatus,
                RefundStatus.REFUND_PENDING, false, record.getFailureReason(), null);
    }

    @Transactional
    public RefundExecutionResult markRefundFailed(String refundNo, String reason) {
        Instant now = now();
        LocalDateTime nowUtc = toUtc(now);
        RefundRecordEntity record = refundRecordMapper.findByRefundNo(refundNo);
        if (record == null) {
            throw TradeException.notFound("REFUND_NOT_FOUND", "Refund not found: " + refundNo);
        }
        TradeOrderEntity order = orderMapper.findByOrderNoForUpdate(record.getOrderNo());
        record = refundRecordMapper.findByAftersaleNoForUpdate(record.getAftersaleNo());
        OrderStatus orderStatus = OrderStatus.valueOf(order.getStatus());

        if (RefundRecordStatus.SUCCEEDED.name().equals(record.getStatus())) {
            return new RefundExecutionResult(
                    record.getRefundNo(), record.getAftersaleNo(), record.getOrderNo(), record.getPaymentNo(),
                    record.getAmount(), record.getCurrency(), RefundRecordStatus.SUCCEEDED, orderStatus,
                    RefundStatus.REFUNDED, false, null, toInstant(record.getRefundedAt()));
        }
        record.setStatus(RefundRecordStatus.FAILED.name());
        record.setFailureReason(truncate(reason, 500));
        record.setNextVerifyAt(null);
        record.setUpdatedAt(nowUtc);
        refundRecordMapper.updateById(record);

        return new RefundExecutionResult(
                record.getRefundNo(), record.getAftersaleNo(), record.getOrderNo(), record.getPaymentNo(),
                record.getAmount(), record.getCurrency(), RefundRecordStatus.FAILED, orderStatus,
                RefundStatus.REFUND_PENDING, false, record.getFailureReason(), null);
    }

    private void settleInventoryCouponAndOutbox(TradeOrderEntity order, Instant paidAt) {
        List<TradeOrderItemEntity> items = orderItemMapper.findByOrderNoOrderBySkuId(order.getOrderNo());
        List<SkuQuantity> skuQuantities = items.stream()
                .map(i -> new SkuQuantity(i.getSkuId(), i.getQuantity()))
                .toList();
        inventoryService.confirmForOrder(order.getOrderNo(), skuQuantities, paidAt);
        if (order.getCouponId() != null) {
            couponTradeService.useLockedForOrder(order.getOrderNo(), paidAt);
        }
        outboxPort.saveOrderPaid(new OrderPaidOutboxCommand(
                "order-paid-" + order.getOrderNo(),
                order.getOrderNo(),
                order.getUserId(),
                order.getPayAmount(),
                paidAt,
                paidAt));
    }

    private void recordCallbackIfPresent(String channel,
                                         String merchantId,
                                         String callbackEventId,
                                         String bizType,
                                         String bizNo,
                                         String channelTradeNo,
                                         String status,
                                         LocalDateTime nowUtc) {
        if (callbackEventId != null && !callbackEventId.isBlank()) {
            callbackEventMapper.insertIgnore(channel, merchantId, callbackEventId,
                    bizType, bizNo, channelTradeNo, status, nowUtc);
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    private static String generateNo(String prefix, Instant now) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        return prefix + NO_TIME.format(now) + suffix;
    }

    private static LocalDateTime toUtc(Instant instant) {
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    private static Instant toInstant(LocalDateTime dt) {
        return dt == null ? null : dt.toInstant(ZoneOffset.UTC);
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }
}
