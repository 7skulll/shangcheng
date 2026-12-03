package com.shangcheng.mall.payment.web;

import com.shangcheng.mall.order.port.CurrentUserProvider;
import com.shangcheng.mall.payment.service.PaymentOrchestrationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
public class PaymentController {

    private final PaymentOrchestrationService paymentService;
    private final CurrentUserProvider currentUserProvider;

    public PaymentController(PaymentOrchestrationService paymentService,
                             CurrentUserProvider currentUserProvider) {
        this.paymentService = paymentService;
        this.currentUserProvider = currentUserProvider;
    }

    @PostMapping("/{orderNo}/payments")
    public PaymentDtos.PaymentResponse initiatePayment(@PathVariable String orderNo) {
        long userId = currentUserProvider.requireCurrentUserId();
        return paymentService.initiatePayment(userId, orderNo);
    }

    @GetMapping("/{orderNo}/payment")
    public PaymentDtos.PaymentResponse queryPayment(@PathVariable String orderNo) {
        long userId = currentUserProvider.requireCurrentUserId();
        return paymentService.queryPayment(userId, orderNo);
    }
}
