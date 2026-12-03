package com.shangcheng.mall.payment.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.shangcheng.mall.coupon.api.CouponTradeService;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.inventory.api.SkuQuantity;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import com.shangcheng.mall.order.domain.TradeOrderItemEntity;
import com.shangcheng.mall.order.mapper.TradeOrderItemMapper;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.order.port.OrderOutboxPort;
import com.shangcheng.mall.order.port.OrderPaidOutboxCommand;
import com.shangcheng.mall.payment.domain.PaymentRecordEntity;
import com.shangcheng.mall.payment.domain.PaymentStatus;
import com.shangcheng.mall.payment.mapper.PaymentRecordMapper;
import com.shangcheng.mall.payment.web.MockPayResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 仅供开发与测试环境的模拟支付，发布环境不装配，避免出现绕过渠道的确认路径。 */
@Profile({"dev", "test"})
@Service
public class MockPaymentService {

    private static final String CHANNEL_MOCK = "MOCK";
    private static final DateTimeFormatter PAY_NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS")
            .withZone(ZoneOffset.UTC);

    private final TradeOrderMapper orderMapper;
    private final TradeOrderItemMapper orderItemMapper;
    private final PaymentRecordMapper paymentRecordMapper;
    private final InventoryApplicationService inventoryService;
    private final CouponTradeService couponTradeService;
    private final OrderOutboxPort outboxPort;
    private final Clock clock;

    public MockPaymentService(TradeOrderMapper orderMapper,
                              TradeOrderItemMapper orderItemMapper,
                              PaymentRecordMapper paymentRecordMapper,
                              InventoryApplicationService inventoryService,
                              CouponTradeService couponTradeService,
                              OrderOutboxPort outboxPort,
                              Clock clock) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.paymentRecordMapper = paymentRecordMapper;
        this.inventoryService = inventoryService;
        this.couponTradeService = couponTradeService;
        this.outboxPort = outboxPort;
        this.clock = clock;
    }

    @Transactional
    public MockPayResponse mockPay(long userId, String orderNo) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        // Conditional UPDATE first to arbitrate concurrent pay/close via InnoDB row lock
        // without opening an earlier REPEATABLE READ snapshot.
        int updated = orderMapper.markPaidIfPendingAndNotExpired(orderNo, userId, nowUtc);
        if (updated == 1) {
            TradeOrderEntity order = orderMapper.findByOrderNo(orderNo);
            PaymentRecordEntity payment = new PaymentRecordEntity();
            payment.setPaymentNo(generatePaymentNo(now));
            payment.setOrderNo(orderNo);
            payment.setUserId(userId);
            payment.setChannel(CHANNEL_MOCK);
            payment.setMerchantId("MOCK_MERCHANT");
            payment.setProductCode("MOCK");
            payment.setAmount(order.getPayAmount());
            payment.setCurrency(order.getCurrency());
            payment.setStatus(PaymentStatus.SUCCEEDED.name());
            payment.setPaidAt(nowUtc);
            payment.setCreatedAt(nowUtc);
            payment.setUpdatedAt(nowUtc);
            paymentRecordMapper.insert(payment);

            List<TradeOrderItemEntity> items = orderItemMapper.findByOrderNoOrderBySkuId(orderNo);
            List<SkuQuantity> skuQuantities = items.stream()
                    .map(i -> new SkuQuantity(i.getSkuId(), i.getQuantity()))
                    .toList();
            inventoryService.confirmForOrder(orderNo, skuQuantities, now);
            if (order.getCouponId() != null) {
                couponTradeService.useLockedForOrder(orderNo, now);
            }
            outboxPort.saveOrderPaid(new OrderPaidOutboxCommand(
                    "order-paid-" + orderNo,
                    orderNo,
                    order.getUserId(),
                    order.getPayAmount(),
                    now,
                    now));
            return toResponse(payment, OrderStatus.PAID);
        }

        TradeOrderEntity current = orderMapper.findByOrderNo(orderNo);
        if (current == null) {
            throw TradeException.notFound("ORDER_NOT_FOUND", "Order not found: " + orderNo);
        }
        if (current.getUserId() != userId) {
            throw TradeException.forbidden("ORDER_FORBIDDEN", "Access denied to order: " + orderNo);
        }
        OrderStatus status = OrderStatus.valueOf(current.getStatus());
        if (status == OrderStatus.PAID || status == OrderStatus.SHIPPED || status == OrderStatus.COMPLETED) {
            PaymentRecordEntity existingPayment = paymentRecordMapper.findByOrderNo(orderNo);
            if (existingPayment != null) {
                return toResponse(existingPayment, status);
            }
            return new MockPayResponse(
                    null,
                    orderNo,
                    status,
                    PaymentStatus.SUCCEEDED,
                    CHANNEL_MOCK,
                    current.getCurrency(),
                    current.getPayAmount(),
                    current.getPaidAt() == null ? null : current.getPaidAt().toInstant(ZoneOffset.UTC));
        }
        if (status == OrderStatus.CLOSED) {
            throw TradeException.conflict("ORDER_CLOSED", "Order is already closed: " + orderNo);
        }
        throw TradeException.conflict("ORDER_EXPIRED", "Order has expired and cannot be paid: " + orderNo);
    }

    private static MockPayResponse toResponse(PaymentRecordEntity payment, OrderStatus orderStatus) {
        return new MockPayResponse(
                payment.getPaymentNo(),
                payment.getOrderNo(),
                orderStatus,
                PaymentStatus.valueOf(payment.getStatus()),
                payment.getChannel(),
                payment.getCurrency(),
                payment.getAmount(),
                payment.getPaidAt().toInstant(ZoneOffset.UTC));
    }

    private static String generatePaymentNo(Instant now) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        return "PAY" + PAY_NO_TIME.format(now) + suffix;
    }
}
