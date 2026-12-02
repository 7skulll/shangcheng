package com.shangcheng.mall.payment.web;

import com.shangcheng.mall.order.port.CurrentUserProvider;
import com.shangcheng.mall.payment.service.MockPaymentService;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Profile({"dev", "test"})
@RestController
@RequestMapping("/api/v1/dev/orders")
public class DevMockPaymentController {

    private final MockPaymentService mockPaymentService;
    private final CurrentUserProvider currentUserProvider;

    public DevMockPaymentController(MockPaymentService mockPaymentService,
                                    CurrentUserProvider currentUserProvider) {
        this.mockPaymentService = mockPaymentService;
        this.currentUserProvider = currentUserProvider;
    }

    @PostMapping("/{orderNo}/mock-pay")
    public MockPayResponse mockPay(@PathVariable String orderNo) {
        long userId = currentUserProvider.requireCurrentUserId();
        return mockPaymentService.mockPay(userId, orderNo);
    }
}
