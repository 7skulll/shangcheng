package com.shangcheng.mall.payment.web;

import com.shangcheng.mall.order.api.OrderAftersaleTradeService;
import com.shangcheng.mall.order.api.RefundExecutionResult;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.UserRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Profile({"dev", "test"})
@RestController
@RequestMapping("/api/v1/dev/refunds")
public class DevMockRefundController {

    private final OrderAftersaleTradeService aftersaleTradeService;
    private final AuthContext authContext;

    public DevMockRefundController(OrderAftersaleTradeService aftersaleTradeService, AuthContext authContext) {
        this.aftersaleTradeService = aftersaleTradeService;
        this.authContext = authContext;
    }

    @PostMapping("/mock-execute")
    public RefundExecutionResult executeMockRefund(@Valid @RequestBody MockRefundRequest request) {
        authContext.requireRole(UserRole.ADMIN);
        return aftersaleTradeService.executeMockRefund(
                request.orderNo(),
                request.aftersaleNo(),
                Boolean.TRUE.equals(request.simulateFailure()),
                request.failureReason());
    }

    public record MockRefundRequest(
            @NotBlank String orderNo,
            @NotBlank String aftersaleNo,
            Boolean simulateFailure,
            String failureReason) {
    }
}
