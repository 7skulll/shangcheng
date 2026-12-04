package com.shangcheng.mall.order.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.shangcheng.mall.governance.config.GovernanceProperties;
import com.shangcheng.mall.governance.lock.DistributedLockExecutor;
import com.shangcheng.mall.order.config.TradeProperties;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.RefundStatus;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import com.shangcheng.mall.order.domain.TradeOrderItemEntity;
import com.shangcheng.mall.order.mapper.TradeOrderItemMapper;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.order.port.CartCheckoutItem;
import com.shangcheng.mall.order.port.CartCheckoutPort;
import com.shangcheng.mall.order.port.CartItemVersion;
import com.shangcheng.mall.order.port.CatalogSkuReader;
import com.shangcheng.mall.order.port.OrderAddressReader;
import com.shangcheng.mall.order.port.OrderAddressSnapshot;
import com.shangcheng.mall.order.port.SkuCheckoutSnapshot;
import com.shangcheng.mall.order.web.OrderAddressResponse;
import com.shangcheng.mall.order.web.OrderItemResponse;
import com.shangcheng.mall.order.web.OrderResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderApplicationService {

    private static final Logger log = LoggerFactory.getLogger(OrderApplicationService.class);

    private final TradeOrderMapper orderMapper;
    private final TradeOrderItemMapper orderItemMapper;
    private final OrderTxService orderTxService;
    private final CatalogSkuReader catalogSkuReader;
    private final CartCheckoutPort cartCheckoutPort;
    private final OrderAddressReader orderAddressReader;
    private final TradeProperties tradeProperties;
    private final DistributedLockExecutor lockExecutor;
    private final GovernanceProperties governanceProperties;
    private final Clock clock;

    public OrderApplicationService(TradeOrderMapper orderMapper,
                                   TradeOrderItemMapper orderItemMapper,
                                   OrderTxService orderTxService,
                                   CatalogSkuReader catalogSkuReader,
                                   CartCheckoutPort cartCheckoutPort,
                                   OrderAddressReader orderAddressReader,
                                   TradeProperties tradeProperties,
                                   DistributedLockExecutor lockExecutor,
                                   GovernanceProperties governanceProperties,
                                   Clock clock) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.orderTxService = orderTxService;
        this.catalogSkuReader = catalogSkuReader;
        this.cartCheckoutPort = cartCheckoutPort;
        this.orderAddressReader = orderAddressReader;
        this.tradeProperties = tradeProperties;
        this.lockExecutor = lockExecutor;
        this.governanceProperties = governanceProperties;
        this.clock = clock;
    }

    public OrderResponse createOrder(long userId, String idempotencyKey, List<CartCheckoutItem> requestedItems) {
        return createOrder(userId, idempotencyKey, requestedItems, null, null);
    }

    public OrderResponse createOrder(long userId,
                                     String idempotencyKey,
                                     List<CartCheckoutItem> requestedItems,
                                     Long couponId,
                                     Long addressId) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw TradeException.badRequest("INVALID_IDEMPOTENCY_KEY", "Idempotency-Key header is required");
        }
        List<CartCheckoutItem> sortedItems = validateAndSortItems(requestedItems);
        String requestHash = OrderRequestHasher.hashRequest(sortedItems, couponId, addressId);

        // Idempotency check BEFORE reading cart so retries succeed even after cart cleanup.
        TradeOrderEntity existing = orderMapper.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
        if (existing != null) {
            return resolveIdempotentOrder(existing, requestHash);
        }

        OrderTxService.CreatedOrderRecord created;
        try {
            verifyCartSelection(userId, sortedItems);

            List<Long> skuIds = sortedItems.stream().map(CartCheckoutItem::skuId).toList();
            Map<Long, SkuCheckoutSnapshot> snapshots = catalogSkuReader.getSkuSnapshots(skuIds);
            verifyCatalogSnapshots(skuIds, snapshots);

            OrderAddressSnapshot addressSnapshot = null;
            if (addressId != null) {
                addressSnapshot = orderAddressReader.findOwnedAddress(userId, addressId)
                        .orElseThrow(() -> TradeException.notFound("ADDRESS_NOT_FOUND",
                                "Address not found for current user: " + addressId));
            }

            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            Instant expireAt = now.plus(tradeProperties.getOrderTimeout());
            OrderAddressSnapshot finalAddressSnapshot = addressSnapshot;
            List<String> skuLockKeys = skuIds.stream()
                    .map(id -> "order:sku:" + id)
                    .toList();
            created = lockExecutor.executeWithOrderedLocks(
                    skuLockKeys,
                    governanceProperties.getLock().isOrderCreateEnabled(),
                    () -> orderTxService.createOrder(
                            userId, idempotencyKey, requestHash, sortedItems, snapshots,
                            couponId, finalAddressSnapshot, now, expireAt));
        } catch (TradeException | DuplicateKeyException e) {
            // Another request can commit and clear the cart between our first lookup and validation.
            TradeOrderEntity raced = orderMapper.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
            if (raced != null) {
                return resolveIdempotentOrder(raced, requestHash);
            }
            throw e;
        }

        List<CartItemVersion> versions = sortedItems.stream()
                .map(i -> new CartItemVersion(i.skuId(), i.cartVersion()))
                .toList();
        try {
            cartCheckoutPort.clearCheckedOutItems(userId, versions);
        } catch (RuntimeException e) {
            log.warn("Failed to clear checked out cart items for userId={}, orderNo={}",
                    userId, created.order().getOrderNo(), e);
        }

        return toOrderResponse(created.order(), created.items());
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrderDetail(long userId, String orderNo) {
        TradeOrderEntity order = orderMapper.findByOrderNo(orderNo);
        if (order == null) {
            throw TradeException.notFound("ORDER_NOT_FOUND", "Order not found: " + orderNo);
        }
        if (order.getUserId() != userId) {
            throw TradeException.forbidden("ORDER_FORBIDDEN", "Access denied to order: " + orderNo);
        }
        List<TradeOrderItemEntity> items = orderItemMapper.findByOrderNoOrderBySkuId(orderNo);
        return toOrderResponse(order, items);
    }

    private OrderResponse resolveIdempotentOrder(TradeOrderEntity existing, String requestHash) {
        if (!existing.getRequestHash().equals(requestHash)) {
            throw TradeException.conflict("IDEMPOTENCY_CONFLICT",
                    "Idempotency-Key already used with different request content");
        }
        List<TradeOrderItemEntity> items = orderItemMapper.findByOrderNoOrderBySkuId(existing.getOrderNo());
        return toOrderResponse(existing, items);
    }

    private List<CartCheckoutItem> validateAndSortItems(List<CartCheckoutItem> requestedItems) {
        if (requestedItems == null || requestedItems.isEmpty()) {
            throw TradeException.badRequest("EMPTY_ITEMS", "items must not be empty");
        }
        Set<Long> seen = new HashSet<>();
        for (CartCheckoutItem item : requestedItems) {
            if (item == null || item.skuId() <= 0 || item.quantity() <= 0 || item.cartVersion() < 0) {
                throw TradeException.badRequest("INVALID_ITEM", "Invalid checkout item");
            }
            if (!seen.add(item.skuId())) {
                throw TradeException.badRequest("DUPLICATE_SKU", "Duplicate skuId in request: " + item.skuId());
            }
        }
        return requestedItems.stream()
                .sorted(Comparator.comparingLong(CartCheckoutItem::skuId))
                .toList();
    }

    private void verifyCartSelection(long userId, List<CartCheckoutItem> sortedRequested) {
        List<CartCheckoutItem> selected = cartCheckoutPort.getSelectedItems(userId);
        if (selected == null || selected.size() != sortedRequested.size()) {
            throw TradeException.conflict("CART_MISMATCH", "Cart selection does not match checkout request");
        }
        Map<Long, CartCheckoutItem> bySku = new HashMap<>();
        for (CartCheckoutItem item : selected) {
            bySku.put(item.skuId(), item);
        }
        for (CartCheckoutItem req : sortedRequested) {
            CartCheckoutItem actual = bySku.get(req.skuId());
            if (actual == null
                    || actual.quantity() != req.quantity()
                    || actual.cartVersion() != req.cartVersion()) {
                throw TradeException.conflict("CART_MISMATCH",
                        "Cart item mismatch for skuId=" + req.skuId());
            }
        }
    }

    private void verifyCatalogSnapshots(List<Long> skuIds, Map<Long, SkuCheckoutSnapshot> snapshots) {
        for (Long skuId : skuIds) {
            SkuCheckoutSnapshot snapshot = snapshots == null ? null : snapshots.get(skuId);
            if (snapshot == null || !snapshot.sellable() || snapshot.unitPriceFen() < 0) {
                throw TradeException.conflict("SKU_UNAVAILABLE", "SKU is missing or not sellable: " + skuId);
            }
        }
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> listUserOrders(long userId, String status, int offset, int limit) {
        int safeOffset = Math.max(0, offset);
        int safeLimit = Math.min(Math.max(1, limit), 100);
        String normalizedStatus = normalizeStatus(status);
        return orderMapper.findByUserId(userId, normalizedStatus, safeOffset, safeLimit).stream()
                .map(order -> toOrderResponse(order, orderItemMapper.findByOrderNoOrderBySkuId(order.getOrderNo())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> listAdminOrders(String status, int offset, int limit) {
        int safeOffset = Math.max(0, offset);
        int safeLimit = Math.min(Math.max(1, limit), 100);
        String normalizedStatus = normalizeStatus(status);
        return orderMapper.findForAdmin(normalizedStatus, safeOffset, safeLimit).stream()
                .map(order -> toOrderResponse(order, orderItemMapper.findByOrderNoOrderBySkuId(order.getOrderNo())))
                .toList();
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return OrderStatus.valueOf(status.trim().toUpperCase()).name();
        } catch (IllegalArgumentException ex) {
            throw TradeException.badRequest("INVALID_ORDER_STATUS", "Invalid order status: " + status);
        }
    }

    public static OrderResponse toOrderResponse(TradeOrderEntity order, List<TradeOrderItemEntity> items) {
        List<OrderItemResponse> itemResponses = items.stream()
                .map(i -> new OrderItemResponse(
                        i.getId(),
                        i.getSkuId(),
                        i.getProductName(),
                        i.getSkuName(),
                        i.getUnitPrice(),
                        i.getQuantity(),
                        i.getLineAmount(),
                        i.getCartVersion()))
                .toList();
        OrderAddressResponse addressResponse = order.getReceiverAddress() == null
                ? null
                : new OrderAddressResponse(
                        order.getAddressId(),
                        order.getReceiverName(),
                        order.getReceiverPhone(),
                        order.getReceiverAddress());
        long discountAmount = order.getDiscountAmount() == null ? 0L : order.getDiscountAmount();
        RefundStatus refundStatus = order.getRefundStatus() == null
                ? RefundStatus.NONE
                : RefundStatus.valueOf(order.getRefundStatus());
        long refundedAmount = order.getRefundedAmount() == null ? 0L : order.getRefundedAmount();
        return new OrderResponse(
                order.getOrderNo(),
                order.getUserId(),
                OrderStatus.valueOf(order.getStatus()),
                refundStatus,
                order.getActiveAftersaleNo(),
                refundedAmount,
                toInstant(order.getRefundedAt()),
                order.getCurrency(),
                order.getTotalAmount(),
                order.getCouponId(),
                discountAmount,
                order.getPayAmount(),
                toInstant(order.getExpireAt()),
                toInstant(order.getPaidAt()),
                toInstant(order.getShippedAt()),
                toInstant(order.getCompletedAt()),
                toInstant(order.getClosedAt()),
                order.getCloseReason(),
                addressResponse,
                toInstant(order.getCreatedAt()),
                itemResponses);
    }

    private static Instant toInstant(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.toInstant(ZoneOffset.UTC);
    }
}
