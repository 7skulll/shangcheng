package com.shangcheng.mall.order.web;

import java.util.List;

import com.shangcheng.mall.order.port.CartCheckoutItem;
import com.shangcheng.mall.order.port.CurrentUserProvider;
import com.shangcheng.mall.order.service.OrderApplicationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderApplicationService orderService;
    private final CurrentUserProvider currentUserProvider;

    public OrderController(OrderApplicationService orderService, CurrentUserProvider currentUserProvider) {
        this.orderService = orderService;
        this.currentUserProvider = currentUserProvider;
    }

    @GetMapping
    public List<OrderResponse> listMyOrders(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit) {
        long userId = currentUserProvider.requireCurrentUserId();
        return orderService.listUserOrders(userId, status, offset, limit);
    }

    @PostMapping
    public OrderResponse createOrder(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {
        long userId = currentUserProvider.requireCurrentUserId();
        List<CartCheckoutItem> items = request.items().stream()
                .map(i -> new CartCheckoutItem(i.skuId(), i.quantity(), i.cartVersion()))
                .toList();
        return orderService.createOrder(userId, idempotencyKey, items, request.couponId(), request.addressId());
    }

    @GetMapping("/{orderNo}")
    public OrderResponse getOrderDetail(@PathVariable String orderNo) {
        long userId = currentUserProvider.requireCurrentUserId();
        return orderService.getOrderDetail(userId, orderNo);
    }
}
