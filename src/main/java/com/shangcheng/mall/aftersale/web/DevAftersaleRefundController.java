package com.shangcheng.mall.aftersale.web;

import com.shangcheng.mall.aftersale.service.AftersaleService;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 模拟退款确认入口，只在开发与测试环境启用。与 SC-008 的 {@code /api/v1/dev/refunds/mock-execute}
 * 不同，这里同时推进售后工单状态。
 */
@Profile({"dev", "test"})
@RestController
@RequestMapping("/api/v1/dev/aftersales")
public class DevAftersaleRefundController {

    private final AftersaleService aftersaleService;
    private final AuthContext authContext;

    public DevAftersaleRefundController(AftersaleService aftersaleService, AuthContext authContext) {
        this.aftersaleService = aftersaleService;
        this.authContext = authContext;
    }

    @PostMapping("/{aftersaleNo}/mock-refund")
    public AftersaleDtos.AftersaleResponse mockRefund(@PathVariable String aftersaleNo,
                                                      @Valid @RequestBody(required = false)
                                                      AftersaleDtos.MockRefundRequest request) {
        AuthenticatedUser admin = authContext.requireRole(UserRole.ADMIN);
        boolean simulateFailure = request != null && Boolean.TRUE.equals(request.simulateFailure());
        return aftersaleService.executeMockRefund(admin.userId(), aftersaleNo, simulateFailure,
                request == null ? null : request.failureReason());
    }
}
