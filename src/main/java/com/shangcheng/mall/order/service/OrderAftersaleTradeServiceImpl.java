package com.shangcheng.mall.order.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.inventory.api.SkuQuantity;
import com.shangcheng.mall.inventory.domain.InventoryActionType;
import com.shangcheng.mall.order.api.AftersaleHoldOutcome;
import com.shangcheng.mall.order.api.AftersaleHoldResult;
import com.shangcheng.mall.order.api.AftersaleReleaseOutcome;
import com.shangcheng.mall.order.api.AftersaleReleaseResult;
import com.shangcheng.mall.order.api.AftersaleRestockResult;
import com.shangcheng.mall.order.api.OrderAftersaleItemSnapshot;
import com.shangcheng.mall.order.api.OrderAftersaleSnapshot;
import com.shangcheng.mall.order.api.OrderAftersaleTradeService;
import com.shangcheng.mall.order.api.RefundExecutionResult;
import com.shangcheng.mall.order.domain.AftersaleType;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.RefundStatus;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import com.shangcheng.mall.order.domain.TradeOrderItemEntity;
import com.shangcheng.mall.order.mapper.TradeOrderItemMapper;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.order.port.OrderOutboxPort;
import com.shangcheng.mall.order.port.OrderRefundedOutboxCommand;
import com.shangcheng.mall.payment.domain.PaymentRecordEntity;
import com.shangcheng.mall.payment.domain.RefundRecordEntity;
import com.shangcheng.mall.payment.domain.RefundRecordStatus;
import com.shangcheng.mall.payment.mapper.PaymentRecordMapper;
import com.shangcheng.mall.payment.mapper.RefundRecordMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderAftersaleTradeServiceImpl implements OrderAftersaleTradeService {

    private static final Duration RETURN_WINDOW = Duration.ofDays(7);
    private static final String CHANNEL_MOCK = "MOCK";
    private static final DateTimeFormatter REFUND_NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS")
            .withZone(ZoneOffset.UTC);

    private final TradeOrderMapper orderMapper;
    private final TradeOrderItemMapper orderItemMapper;
    private final PaymentRecordMapper paymentRecordMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final InventoryApplicationService inventoryService;
    private final OrderOutboxPort outboxPort;
    private final Clock clock;

    public OrderAftersaleTradeServiceImpl(TradeOrderMapper orderMapper,
                                          TradeOrderItemMapper orderItemMapper,
                                          PaymentRecordMapper paymentRecordMapper,
                                          RefundRecordMapper refundRecordMapper,
                                          InventoryApplicationService inventoryService,
                                          OrderOutboxPort outboxPort,
                                          Clock clock) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.paymentRecordMapper = paymentRecordMapper;
        this.refundRecordMapper = refundRecordMapper;
        this.inventoryService = inventoryService;
        this.outboxPort = outboxPort;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public OrderAftersaleSnapshot getOrderSnapshotForAftersale(long userId, String orderNo) {
        TradeOrderEntity order = orderMapper.findByOrderNo(orderNo);
        if (order == null) {
            throw TradeException.notFound("ORDER_NOT_FOUND", "Order not found: " + orderNo);
        }
        if (order.getUserId() != userId) {
            throw TradeException.forbidden("ORDER_FORBIDDEN", "Access denied to order: " + orderNo);
        }
        PaymentRecordEntity payment = paymentRecordMapper.findByOrderNo(orderNo);
        List<OrderAftersaleItemSnapshot> items = orderItemMapper.findByOrderNoOrderBySkuId(orderNo).stream()
                .map(i -> new OrderAftersaleItemSnapshot(
                        i.getId(),
                        i.getSkuId(),
                        i.getProductName(),
                        i.getSkuName(),
                        i.getUnitPrice(),
                        i.getQuantity(),
                        i.getLineAmount()))
                .toList();

        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        OrderStatus orderStatus = OrderStatus.valueOf(order.getStatus());
        RefundStatus refundStatus = resolveRefundStatus(order);
        boolean noHoldAndNotRefunded = order.getActiveAftersaleNo() == null && refundStatus == RefundStatus.NONE;
        boolean hasRefundablePayment = payment != null && order.getPayAmount() > 0;
        Instant completedAt = toInstant(order.getCompletedAt());

        boolean eligibleForRefundOnly = noHoldAndNotRefunded && hasRefundablePayment && orderStatus == OrderStatus.PAID;
        boolean eligibleForReturnAndRefund = noHoldAndNotRefunded && hasRefundablePayment
                && orderStatus == OrderStatus.COMPLETED
                && completedAt != null
                && !now.isAfter(completedAt.plus(RETURN_WINDOW));

        return new OrderAftersaleSnapshot(
                order.getOrderNo(),
                order.getUserId(),
                orderStatus,
                refundStatus,
                order.getActiveAftersaleNo(),
                order.getPayAmount(),
                order.getRefundedAmount() == null ? 0L : order.getRefundedAmount(),
                order.getCurrency(),
                payment == null ? null : payment.getPaymentNo(),
                toInstant(order.getPaidAt()),
                completedAt,
                eligibleForRefundOnly,
                eligibleForReturnAndRefund,
                items);
    }

    @Override
    @Transactional
    public AftersaleHoldResult reserveAftersale(long userId, String orderNo, String aftersaleNo, AftersaleType type) {
        validateAftersaleNo(aftersaleNo);
        if (type == null) {
            throw TradeException.badRequest("INVALID_AFTERSALE_TYPE", "aftersale type must not be null");
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime nowUtc = toUtc(now);

        // Lock order row first to arbitrate against concurrent shipping or concurrent aftersale requests.
        TradeOrderEntity order = orderMapper.findByOrderNoForUpdate(orderNo);
        if (order == null) {
            throw TradeException.notFound("ORDER_NOT_FOUND", "Order not found: " + orderNo);
        }
        if (order.getUserId() != userId) {
            throw TradeException.forbidden("ORDER_FORBIDDEN", "Access denied to order: " + orderNo);
        }

        OrderStatus status = OrderStatus.valueOf(order.getStatus());
        RefundStatus refundStatus = resolveRefundStatus(order);
        PaymentRecordEntity payment = paymentRecordMapper.findByOrderNo(orderNo);

        if (aftersaleNo.equals(order.getActiveAftersaleNo())) {
            return new AftersaleHoldResult(
                    orderNo,
                    aftersaleNo,
                    status,
                    order.getPayAmount(),
                    order.getCurrency(),
                    payment == null ? null : payment.getPaymentNo(),
                    AftersaleHoldOutcome.ALREADY_RESERVED);
        }
        if (refundStatus == RefundStatus.REFUNDED) {
            throw TradeException.conflict("ORDER_ALREADY_REFUNDED", "Order has already been refunded: " + orderNo);
        }
        if (order.getActiveAftersaleNo() != null) {
            throw TradeException.conflict("ORDER_AFTERSALE_CONFLICT",
                    "Order already has an active aftersale hold: " + order.getActiveAftersaleNo());
        }
        if (payment == null) {
            throw TradeException.conflict("PAYMENT_NOT_FOUND", "Payment record not found for order: " + orderNo);
        }

        if (order.getPayAmount() <= 0) {
            throw TradeException.conflict("INVALID_REFUND_AMOUNT", "Order has no payment amount to refund: " + orderNo);
        }

        if (type == AftersaleType.REFUND_ONLY) {
            if (status != OrderStatus.PAID) {
                throw TradeException.conflict("AFTERSALE_ORDER_STATE_INVALID",
                        "REFUND_ONLY requires PAID status, actual: " + status);
            }
        } else {
            if (status != OrderStatus.COMPLETED) {
                throw TradeException.conflict("AFTERSALE_ORDER_STATE_INVALID",
                        "RETURN_AND_REFUND requires COMPLETED status, actual: " + status);
            }
            Instant completedAt = toInstant(order.getCompletedAt());
            if (completedAt == null || now.isAfter(completedAt.plus(RETURN_WINDOW))) {
                throw TradeException.conflict("AFTERSALE_WINDOW_EXPIRED",
                        "Return aftersale window (7 days after completion) has expired for order: " + orderNo);
            }
        }

        int updated = orderMapper.reserveAftersaleHold(orderNo, aftersaleNo, nowUtc);
        if (updated != 1) {
            throw TradeException.conflict("ORDER_AFTERSALE_CONFLICT", "Failed to reserve aftersale hold for: " + orderNo);
        }
        return new AftersaleHoldResult(
                orderNo,
                aftersaleNo,
                status,
                order.getPayAmount(),
                order.getCurrency(),
                payment.getPaymentNo(),
                AftersaleHoldOutcome.RESERVED);
    }

    @Override
    @Transactional
    public AftersaleReleaseResult releaseAftersale(String orderNo, String aftersaleNo) {
        validateAftersaleNo(aftersaleNo);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime nowUtc = toUtc(now);

        TradeOrderEntity order = orderMapper.findByOrderNoForUpdate(orderNo);
        if (order == null) {
            throw TradeException.notFound("ORDER_NOT_FOUND", "Order not found: " + orderNo);
        }
        if (resolveRefundStatus(order) == RefundStatus.REFUNDED) {
            throw TradeException.conflict("ORDER_ALREADY_REFUNDED", "Cannot release hold of refunded order: " + orderNo);
        }
        if (order.getActiveAftersaleNo() == null) {
            return new AftersaleReleaseResult(orderNo, aftersaleNo, AftersaleReleaseOutcome.ALREADY_RELEASED);
        }
        if (!aftersaleNo.equals(order.getActiveAftersaleNo())) {
            throw TradeException.conflict("AFTERSALE_HOLD_MISMATCH",
                    "Order is held by a different aftersale: " + order.getActiveAftersaleNo());
        }

        int updated = orderMapper.releaseAftersaleHold(orderNo, aftersaleNo, nowUtc);
        if (updated != 1) {
            throw TradeException.conflict("AFTERSALE_RELEASE_FAILED", "Failed to release aftersale hold for: " + orderNo);
        }
        return new AftersaleReleaseResult(orderNo, aftersaleNo, AftersaleReleaseOutcome.RELEASED);
    }

    @Override
    @Transactional
    public AftersaleRestockResult restockForReturnAcceptance(String orderNo, String aftersaleNo) {
        validateAftersaleNo(aftersaleNo);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime nowUtc = toUtc(now);

        // Lock order row first, then update inventory in SKU order.
        TradeOrderEntity order = orderMapper.findByOrderNoForUpdate(orderNo);
        if (order == null) {
            throw TradeException.notFound("ORDER_NOT_FOUND", "Order not found: " + orderNo);
        }
        OrderStatus status = OrderStatus.valueOf(order.getStatus());
        if (status != OrderStatus.COMPLETED) {
            throw TradeException.conflict("RETURN_ORDER_NOT_COMPLETED",
                    "Return acceptance requires COMPLETED order, actual: " + status);
        }
        if (resolveRefundStatus(order) == RefundStatus.REFUNDED) {
            throw TradeException.conflict("ORDER_ALREADY_REFUNDED", "Order has already been refunded: " + orderNo);
        }
        if (!aftersaleNo.equals(order.getActiveAftersaleNo())) {
            throw TradeException.conflict("AFTERSALE_HOLD_MISMATCH",
                    "Order is not held by aftersale: " + aftersaleNo);
        }

        List<SkuQuantity> skuQuantities = loadOrderSkuQuantities(orderNo);
        boolean restocked = inventoryService.restockForAftersale(
                aftersaleNo, InventoryActionType.RETURN_RESTOCK, skuQuantities, now);
        orderMapper.markRefundPending(orderNo, aftersaleNo, nowUtc);
        return new AftersaleRestockResult(orderNo, aftersaleNo, restocked, skuQuantities);
    }

    @Override
    @Transactional
    public RefundExecutionResult executeMockRefund(String orderNo, String aftersaleNo) {
        return executeMockRefund(orderNo, aftersaleNo, false, null);
    }

    @Override
    @Transactional
    public RefundExecutionResult executeMockRefund(String orderNo,
                                                   String aftersaleNo,
                                                   boolean simulateFailure,
                                                   String failureReason) {
        validateAftersaleNo(aftersaleNo);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime nowUtc = toUtc(now);

        // Lock order row first, then refund_record, then sku_inventory.
        TradeOrderEntity order = orderMapper.findByOrderNoForUpdate(orderNo);
        if (order == null) {
            throw TradeException.notFound("ORDER_NOT_FOUND", "Order not found: " + orderNo);
        }
        OrderStatus orderStatus = OrderStatus.valueOf(order.getStatus());
        RefundStatus refundStatus = resolveRefundStatus(order);

        RefundRecordEntity existing = refundRecordMapper.findByAftersaleNoForUpdate(aftersaleNo);
        if (existing != null && RefundRecordStatus.SUCCEEDED.name().equals(existing.getStatus())) {
            if (!orderNo.equals(existing.getOrderNo())) {
                throw TradeException.conflict("AFTERSALE_ORDER_MISMATCH",
                        "Aftersale refund record belongs to a different order: " + existing.getOrderNo());
            }
            return new RefundExecutionResult(
                    existing.getRefundNo(),
                    existing.getAftersaleNo(),
                    existing.getOrderNo(),
                    existing.getPaymentNo(),
                    existing.getAmount(),
                    existing.getCurrency(),
                    RefundRecordStatus.SUCCEEDED,
                    orderStatus,
                    refundStatus,
                    false,
                    null,
                    toInstant(existing.getRefundedAt()));
        }

        if (refundStatus == RefundStatus.REFUNDED) {
            throw TradeException.conflict("ORDER_ALREADY_REFUNDED", "Order has already been refunded: " + orderNo);
        }
        if (!aftersaleNo.equals(order.getActiveAftersaleNo())) {
            throw TradeException.conflict("AFTERSALE_HOLD_REQUIRED",
                    "Order is not held by aftersale: " + aftersaleNo);
        }
        if (orderStatus != OrderStatus.PAID && orderStatus != OrderStatus.COMPLETED) {
            throw TradeException.conflict("REFUND_ORDER_STATE_INVALID",
                    "Refund requires PAID or COMPLETED order, actual: " + orderStatus);
        }

        PaymentRecordEntity payment = paymentRecordMapper.findByOrderNo(orderNo);
        if (payment == null) {
            throw TradeException.conflict("PAYMENT_NOT_FOUND", "Payment record not found for order: " + orderNo);
        }

        if (orderStatus == OrderStatus.COMPLETED
                && !inventoryService.hasAftersaleRestock(aftersaleNo, InventoryActionType.RETURN_RESTOCK)) {
            throw TradeException.conflict("RETURN_NOT_ACCEPTED",
                    "Completed order requires return acceptance restock before refund: " + aftersaleNo);
        }

        long refundAmount = order.getPayAmount();
        if (refundAmount <= 0 || refundAmount > payment.getAmount()) {
            throw TradeException.conflict("INVALID_REFUND_AMOUNT",
                    "Refund amount exceeds paid amount for order: " + orderNo);
        }

        RefundRecordEntity record = existing;
        if (record == null) {
            record = new RefundRecordEntity();
            record.setRefundNo(generateRefundNo(now));
            record.setAftersaleNo(aftersaleNo);
            record.setOrderNo(orderNo);
            record.setPaymentNo(payment.getPaymentNo());
            record.setUserId(order.getUserId());
            record.setChannel(CHANNEL_MOCK);
            record.setMerchantId("MOCK_MERCHANT");
            record.setAmount(refundAmount);
            record.setCurrency(order.getCurrency());
            record.setStatus(RefundRecordStatus.PENDING.name());
            record.setCreatedAt(nowUtc);
            record.setUpdatedAt(nowUtc);
            refundRecordMapper.insert(record);
        }

        if (simulateFailure) {
            String reason = (failureReason == null || failureReason.isBlank())
                    ? "Simulated mock refund channel failure"
                    : failureReason;
            record.setStatus(RefundRecordStatus.FAILED.name());
            record.setFailureReason(reason);
            record.setUpdatedAt(nowUtc);
            refundRecordMapper.updateById(record);
            orderMapper.markRefundPending(orderNo, aftersaleNo, nowUtc);
            return new RefundExecutionResult(
                    record.getRefundNo(),
                    aftersaleNo,
                    orderNo,
                    payment.getPaymentNo(),
                    refundAmount,
                    order.getCurrency(),
                    RefundRecordStatus.FAILED,
                    orderStatus,
                    RefundStatus.REFUND_PENDING,
                    false,
                    reason,
                    null);
        }

        record.setStatus(RefundRecordStatus.SUCCEEDED.name());
        record.setFailureReason(null);
        record.setRefundedAt(nowUtc);
        record.setUpdatedAt(nowUtc);
        refundRecordMapper.updateById(record);

        int updatedOrder = orderMapper.markRefunded(orderNo, aftersaleNo, refundAmount, nowUtc);
        if (updatedOrder != 1) {
            throw TradeException.conflict("ORDER_REFUND_STATE_CONFLICT",
                    "Failed to mark order as refunded: " + orderNo);
        }

        boolean restocked = false;
        if (orderStatus == OrderStatus.PAID) {
            List<SkuQuantity> skuQuantities = loadOrderSkuQuantities(orderNo);
            restocked = inventoryService.restockForAftersale(
                    aftersaleNo, InventoryActionType.REFUND_RESTOCK, skuQuantities, now);
        }

        outboxPort.saveOrderRefunded(new OrderRefundedOutboxCommand(
                "order-refunded-" + aftersaleNo,
                orderNo,
                aftersaleNo,
                order.getUserId(),
                refundAmount,
                now,
                now));

        return new RefundExecutionResult(
                record.getRefundNo(),
                aftersaleNo,
                orderNo,
                payment.getPaymentNo(),
                refundAmount,
                order.getCurrency(),
                RefundRecordStatus.SUCCEEDED,
                orderStatus,
                RefundStatus.REFUNDED,
                restocked,
                null,
                now);
    }

    private List<SkuQuantity> loadOrderSkuQuantities(String orderNo) {
        List<TradeOrderItemEntity> items = orderItemMapper.findByOrderNoOrderBySkuId(orderNo);
        return items.stream()
                .map(i -> new SkuQuantity(i.getSkuId(), i.getQuantity()))
                .toList();
    }

    private static void validateAftersaleNo(String aftersaleNo) {
        if (aftersaleNo == null || aftersaleNo.isBlank() || aftersaleNo.length() > 64) {
            throw TradeException.badRequest("INVALID_AFTERSALE_NO", "aftersaleNo is required");
        }
    }

    private static RefundStatus resolveRefundStatus(TradeOrderEntity order) {
        return order.getRefundStatus() == null
                ? RefundStatus.NONE
                : RefundStatus.valueOf(order.getRefundStatus());
    }

    private static String generateRefundNo(Instant now) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        return "RFD" + REFUND_NO_TIME.format(now) + suffix;
    }

    private static LocalDateTime toUtc(Instant instant) {
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    private static Instant toInstant(LocalDateTime dt) {
        return dt == null ? null : dt.toInstant(ZoneOffset.UTC);
    }
}
