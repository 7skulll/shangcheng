package com.shangcheng.mall.order.service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.shangcheng.mall.coupon.api.CouponTradeService;
import com.shangcheng.mall.coupon.api.LockedCouponDiscount;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.inventory.api.SkuQuantity;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import com.shangcheng.mall.order.domain.TradeOrderItemEntity;
import com.shangcheng.mall.order.mapper.OrderCartConsumptionMapper;
import com.shangcheng.mall.order.mapper.TradeOrderItemMapper;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.order.port.CartCheckoutItem;
import com.shangcheng.mall.order.port.OrderAddressSnapshot;
import com.shangcheng.mall.order.port.OrderExpiryOutboxCommand;
import com.shangcheng.mall.order.port.OrderOutboxPort;
import com.shangcheng.mall.order.port.SkuCheckoutSnapshot;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderTxService {

    private static final DateTimeFormatter ORDER_NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS")
            .withZone(ZoneOffset.UTC);

    private final TradeOrderMapper orderMapper;
    private final TradeOrderItemMapper orderItemMapper;
    private final OrderCartConsumptionMapper cartConsumptionMapper;
    private final InventoryApplicationService inventoryService;
    private final CouponTradeService couponTradeService;
    private final OrderOutboxPort outboxPort;

    public OrderTxService(TradeOrderMapper orderMapper,
                          TradeOrderItemMapper orderItemMapper,
                          OrderCartConsumptionMapper cartConsumptionMapper,
                          InventoryApplicationService inventoryService,
                          CouponTradeService couponTradeService,
                          OrderOutboxPort outboxPort) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.cartConsumptionMapper = cartConsumptionMapper;
        this.inventoryService = inventoryService;
        this.couponTradeService = couponTradeService;
        this.outboxPort = outboxPort;
    }

    @Transactional
    public CreatedOrderRecord createOrder(long userId,
                                          String idempotencyKey,
                                          String requestHash,
                                          List<CartCheckoutItem> sortedItems,
                                          Map<Long, SkuCheckoutSnapshot> snapshots,
                                          Long couponId,
                                          OrderAddressSnapshot addressSnapshot,
                                          Instant now,
                                          Instant expireAt) {
        Instant truncatedNow = now.truncatedTo(ChronoUnit.MILLIS);
        Instant truncatedExpireAt = expireAt.truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime nowUtc = LocalDateTime.ofInstant(truncatedNow, ZoneOffset.UTC);
        LocalDateTime expireAtUtc = LocalDateTime.ofInstant(truncatedExpireAt, ZoneOffset.UTC);

        String orderNo = generateOrderNo(truncatedNow);
        long totalAmount = 0L;
        List<TradeOrderItemEntity> itemEntities = new ArrayList<>(sortedItems.size());
        List<SkuQuantity> skuQuantities = new ArrayList<>(sortedItems.size());

        for (CartCheckoutItem item : sortedItems) {
            try {
                cartConsumptionMapper.insert(userId, item.skuId(), item.cartVersion());
            } catch (DuplicateKeyException ex) {
                throw TradeException.conflict("CART_MISMATCH",
                        "Cart item version was already checked out for skuId=" + item.skuId());
            }
            SkuCheckoutSnapshot snapshot = snapshots.get(item.skuId());
            long lineAmount = Math.multiplyExact(snapshot.unitPriceFen(), (long) item.quantity());
            totalAmount = Math.addExact(totalAmount, lineAmount);

            TradeOrderItemEntity itemEntity = new TradeOrderItemEntity();
            itemEntity.setOrderNo(orderNo);
            itemEntity.setSkuId(item.skuId());
            itemEntity.setProductName(snapshot.productName());
            itemEntity.setSkuName(snapshot.skuName());
            itemEntity.setUnitPrice(snapshot.unitPriceFen());
            itemEntity.setQuantity(item.quantity());
            itemEntity.setLineAmount(lineAmount);
            itemEntity.setCartVersion(item.cartVersion());
            itemEntity.setCreatedAt(nowUtc);
            itemEntities.add(itemEntity);

            skuQuantities.add(new SkuQuantity(item.skuId(), item.quantity()));
        }

        long discountAmount = 0L;
        Long appliedCouponId = null;
        if (couponId != null) {
            LockedCouponDiscount locked = couponTradeService.lockForOrder(
                    userId, couponId, orderNo, totalAmount, truncatedNow);
            appliedCouponId = locked.couponId();
            discountAmount = locked.discountFen();
        }
        long payAmount = totalAmount - discountAmount;

        TradeOrderEntity orderEntity = new TradeOrderEntity();
        orderEntity.setOrderNo(orderNo);
        orderEntity.setUserId(userId);
        orderEntity.setIdempotencyKey(idempotencyKey);
        orderEntity.setRequestHash(requestHash);
        orderEntity.setStatus(OrderStatus.PENDING_PAYMENT.name());
        orderEntity.setCurrency("CNY");
        orderEntity.setTotalAmount(totalAmount);
        orderEntity.setCouponId(appliedCouponId);
        orderEntity.setDiscountAmount(discountAmount);
        orderEntity.setPayAmount(payAmount);
        orderEntity.setExpireAt(expireAtUtc);
        if (addressSnapshot != null) {
            orderEntity.setAddressId(addressSnapshot.addressId());
            orderEntity.setReceiverName(addressSnapshot.receiverName());
            orderEntity.setReceiverPhone(addressSnapshot.receiverPhone());
            orderEntity.setReceiverAddress(addressSnapshot.receiverAddress());
        }
        orderEntity.setCreatedAt(nowUtc);
        orderEntity.setUpdatedAt(nowUtc);
        orderMapper.insert(orderEntity);

        for (TradeOrderItemEntity itemEntity : itemEntities) {
            orderItemMapper.insert(itemEntity);
        }

        inventoryService.reserveForOrder(orderNo, skuQuantities, truncatedNow);

        String eventId = UUID.randomUUID().toString();
        outboxPort.saveOrderExpiryRequested(new OrderExpiryOutboxCommand(
                eventId,
                OrderExpiryOutboxCommand.EVENT_TYPE,
                orderNo,
                truncatedNow,
                truncatedExpireAt));

        return new CreatedOrderRecord(orderEntity, itemEntities);
    }

    private static String generateOrderNo(Instant now) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        return "ORD" + ORDER_NO_TIME.format(now) + suffix;
    }

    public record CreatedOrderRecord(TradeOrderEntity order, List<TradeOrderItemEntity> items) {
    }
}
