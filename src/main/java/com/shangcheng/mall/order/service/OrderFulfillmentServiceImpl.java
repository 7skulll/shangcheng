package com.shangcheng.mall.order.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import com.shangcheng.mall.order.api.OrderFulfillmentOutcome;
import com.shangcheng.mall.order.api.OrderFulfillmentResult;
import com.shangcheng.mall.order.api.OrderFulfillmentService;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.RefundStatus;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.order.port.OrderCompletedOutboxCommand;
import com.shangcheng.mall.order.port.OrderOutboxPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderFulfillmentServiceImpl implements OrderFulfillmentService {

    private final TradeOrderMapper orderMapper;
    private final OrderOutboxPort outboxPort;
    private final Clock clock;

    public OrderFulfillmentServiceImpl(TradeOrderMapper orderMapper,
                                       OrderOutboxPort outboxPort,
                                       Clock clock) {
        this.orderMapper = orderMapper;
        this.outboxPort = outboxPort;
        this.clock = clock;
    }

    @Override
    @Transactional
    public OrderFulfillmentResult markOrderShipped(String orderNo) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        // Conditional UPDATE first to arbitrate concurrent transitions via InnoDB row lock.
        int updated = orderMapper.markShippedIfPaidWithAddress(orderNo, nowUtc);
        if (updated == 1) {
            return new OrderFulfillmentResult(orderNo, OrderStatus.SHIPPED, OrderFulfillmentOutcome.SHIPPED, now);
        }

        TradeOrderEntity current = orderMapper.findByOrderNo(orderNo);
        if (current == null) {
            throw TradeException.notFound("ORDER_NOT_FOUND", "Order not found: " + orderNo);
        }
        OrderStatus status = OrderStatus.valueOf(current.getStatus());
        if (status == OrderStatus.SHIPPED || status == OrderStatus.COMPLETED) {
            return new OrderFulfillmentResult(
                    orderNo,
                    status,
                    OrderFulfillmentOutcome.ALREADY_SHIPPED,
                    toInstant(current.getShippedAt()));
        }
        if (status == OrderStatus.PAID) {
            if (RefundStatus.REFUNDED.name().equals(current.getRefundStatus())) {
                throw TradeException.conflict("ORDER_ALREADY_REFUNDED",
                        "Order has already been refunded and cannot be shipped: " + orderNo);
            }
            if (current.getActiveAftersaleNo() != null && !current.getActiveAftersaleNo().isBlank()) {
                throw TradeException.conflict("ORDER_AFTERSALE_IN_PROGRESS",
                        "Order has an active aftersale hold and cannot be shipped: " + orderNo);
            }
            if (!hasAddressSnapshot(current)) {
                throw TradeException.conflict("ORDER_ADDRESS_MISSING",
                        "Order cannot be shipped without a receiver address snapshot: " + orderNo);
            }
        }
        throw TradeException.conflict("ORDER_NOT_PAID",
                "Order cannot transition to SHIPPED from status " + status + ": " + orderNo);
    }

    @Override
    @Transactional
    public OrderFulfillmentResult confirmOrderReceived(long userId, String orderNo) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        int updated = orderMapper.markCompletedIfShipped(orderNo, userId, nowUtc);
        if (updated == 1) {
            TradeOrderEntity completedOrder = orderMapper.findByOrderNo(orderNo);
            outboxPort.saveOrderCompleted(new OrderCompletedOutboxCommand(
                    "order-completed-" + orderNo,
                    orderNo,
                    completedOrder.getUserId(),
                    completedOrder.getPayAmount(),
                    now,
                    now));
            return new OrderFulfillmentResult(orderNo, OrderStatus.COMPLETED, OrderFulfillmentOutcome.COMPLETED, now);
        }

        TradeOrderEntity current = orderMapper.findByOrderNo(orderNo);
        if (current == null) {
            throw TradeException.notFound("ORDER_NOT_FOUND", "Order not found: " + orderNo);
        }
        if (current.getUserId() != userId) {
            throw TradeException.forbidden("ORDER_FORBIDDEN", "Access denied to order: " + orderNo);
        }
        OrderStatus status = OrderStatus.valueOf(current.getStatus());
        if (status == OrderStatus.COMPLETED) {
            return new OrderFulfillmentResult(
                    orderNo,
                    OrderStatus.COMPLETED,
                    OrderFulfillmentOutcome.ALREADY_COMPLETED,
                    toInstant(current.getCompletedAt()));
        }
        throw TradeException.conflict("ORDER_NOT_SHIPPED",
                "Order cannot transition to COMPLETED from status " + status + ": " + orderNo);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Long> findOrderOwnerId(String orderNo) {
        return Optional.ofNullable(orderMapper.findByOrderNo(orderNo)).map(TradeOrderEntity::getUserId);
    }

    private static boolean hasAddressSnapshot(TradeOrderEntity order) {
        return order.getReceiverName() != null && !order.getReceiverName().isBlank()
                && order.getReceiverPhone() != null && !order.getReceiverPhone().isBlank()
                && order.getReceiverAddress() != null && !order.getReceiverAddress().isBlank();
    }

    private static Instant toInstant(LocalDateTime dt) {
        return dt == null ? null : dt.toInstant(ZoneOffset.UTC);
    }
}
