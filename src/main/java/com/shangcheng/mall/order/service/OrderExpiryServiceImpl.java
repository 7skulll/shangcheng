package com.shangcheng.mall.order.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.shangcheng.mall.coupon.api.CouponTradeService;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.inventory.api.SkuQuantity;
import com.shangcheng.mall.order.api.ExpiredOrderCursor;
import com.shangcheng.mall.order.api.OrderCloseOutcome;
import com.shangcheng.mall.order.api.OrderCloseResult;
import com.shangcheng.mall.order.api.OrderExpiryService;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import com.shangcheng.mall.order.mapper.TradeOrderItemMapper;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.payment.domain.PaymentRecordEntity;
import com.shangcheng.mall.payment.mapper.PaymentRecordMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderExpiryServiceImpl implements OrderExpiryService {

    private static final String CLOSE_REASON_TIMEOUT = "TIMEOUT";

    private final TradeOrderMapper orderMapper;
    private final TradeOrderItemMapper orderItemMapper;
    private final PaymentRecordMapper paymentRecordMapper;
    private final InventoryApplicationService inventoryService;
    private final CouponTradeService couponTradeService;
    private final Clock clock;

    public OrderExpiryServiceImpl(TradeOrderMapper orderMapper,
                                  TradeOrderItemMapper orderItemMapper,
                                  PaymentRecordMapper paymentRecordMapper,
                                  InventoryApplicationService inventoryService,
                                  CouponTradeService couponTradeService,
                                  Clock clock) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.paymentRecordMapper = paymentRecordMapper;
        this.inventoryService = inventoryService;
        this.couponTradeService = couponTradeService;
        this.clock = clock;
    }

    @Override
    @Transactional
    public OrderCloseResult closeExpiredOrder(String orderNo) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        TradeOrderEntity current = orderMapper.findByOrderNoForUpdate(orderNo);
        if (current == null) {
            return new OrderCloseResult(orderNo, OrderCloseOutcome.NOT_FOUND, null);
        }
        OrderStatus status = OrderStatus.valueOf(current.getStatus());
        if (status == OrderStatus.PENDING_PAYMENT && !current.getExpireAt().isAfter(nowUtc)) {
            // A payment request may have appeared since the orchestration layer read the order.
            PaymentRecordEntity payment = paymentRecordMapper.findByOrderNoForUpdate(orderNo);
            if (payment != null && !payment.isMockChannel()) {
                return new OrderCloseResult(orderNo, OrderCloseOutcome.PENDING_VERIFICATION, status);
            }
            int updated = orderMapper.markClosedIfPendingAndExpired(orderNo, CLOSE_REASON_TIMEOUT, nowUtc);
            if (updated == 1) {
                List<SkuQuantity> skuQuantities = orderItemMapper.findByOrderNoOrderBySkuId(orderNo).stream()
                        .map(i -> new SkuQuantity(i.getSkuId(), i.getQuantity()))
                        .toList();
                inventoryService.releaseForOrder(orderNo, skuQuantities, now);
                couponTradeService.releaseLockedForOrder(orderNo, now);
                return new OrderCloseResult(orderNo, OrderCloseOutcome.CLOSED, OrderStatus.CLOSED);
            }
        }

        return switch (status) {
            case CLOSED -> new OrderCloseResult(orderNo, OrderCloseOutcome.ALREADY_CLOSED, OrderStatus.CLOSED);
            case PAID, SHIPPED, COMPLETED ->
                    new OrderCloseResult(orderNo, OrderCloseOutcome.ALREADY_PAID, status);
            case PENDING_PAYMENT ->
                    new OrderCloseResult(orderNo, OrderCloseOutcome.NOT_EXPIRED, OrderStatus.PENDING_PAYMENT);
        };
    }

    @Override
    @Transactional(readOnly = true)
    public List<ExpiredOrderCursor> findExpiredPendingOrders(Instant asOf,
                                                             Instant afterExpireAt,
                                                             String afterOrderNo,
                                                             int limit) {
        if (asOf == null) {
            throw new IllegalArgumentException("asOf must not be null");
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        LocalDateTime asOfUtc = LocalDateTime.ofInstant(asOf.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
        LocalDateTime afterExpireAtUtc = afterExpireAt == null
                ? null
                : LocalDateTime.ofInstant(afterExpireAt.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
        return orderMapper.findExpiredPendingOrders(asOfUtc, afterExpireAtUtc, afterOrderNo, limit).stream()
                .map(row -> new ExpiredOrderCursor(row.getOrderNo(), row.getExpireAt().toInstant(ZoneOffset.UTC)))
                .toList();
    }
}
