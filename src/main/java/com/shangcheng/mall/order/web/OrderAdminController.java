package com.shangcheng.mall.order.web;

import java.util.List;

import com.shangcheng.mall.order.service.OrderApplicationService;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.UserRole;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/orders")
public class OrderAdminController {

    private final OrderApplicationService orderService;
    private final AuthContext authContext;

    public OrderAdminController(OrderApplicationService orderService, AuthContext authContext) {
        this.orderService = orderService;
        this.authContext = authContext;
    }

    @GetMapping
    public List<OrderResponse> listOrders(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit) {
        authContext.requireRole(UserRole.ADMIN);
        return orderService.listAdminOrders(status, offset, limit);
    }
}
