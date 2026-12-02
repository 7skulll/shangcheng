package com.shangcheng.mall.aftersale.web;

import java.util.List;

import com.shangcheng.mall.aftersale.service.AftersaleService;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/aftersales")
public class AftersaleAdminController {

    private final AftersaleService aftersaleService;
    private final AuthContext authContext;

    public AftersaleAdminController(AftersaleService aftersaleService, AuthContext authContext) {
        this.aftersaleService = aftersaleService;
        this.authContext = authContext;
    }

    @GetMapping
    public List<AftersaleDtos.AftersaleResponse> list(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit) {
        authContext.requireRole(UserRole.ADMIN);
        return aftersaleService.listForAdmin(status, offset, limit);
    }

    @PostMapping("/{aftersaleNo}/approve")
    public AftersaleDtos.AftersaleResponse approve(@PathVariable String aftersaleNo,
                                                   @Valid @RequestBody(required = false)
                                                   AftersaleDtos.ReviewRequest request) {
        AuthenticatedUser admin = authContext.requireRole(UserRole.ADMIN);
        return aftersaleService.approve(admin.userId(), aftersaleNo, request == null ? null : request.note());
    }

    @PostMapping("/{aftersaleNo}/reject")
    public AftersaleDtos.AftersaleResponse reject(@PathVariable String aftersaleNo,
                                                  @Valid @RequestBody(required = false)
                                                  AftersaleDtos.ReviewRequest request) {
        AuthenticatedUser admin = authContext.requireRole(UserRole.ADMIN);
        return aftersaleService.reject(admin.userId(), aftersaleNo, request == null ? null : request.note());
    }

    @PostMapping("/{aftersaleNo}/return-acceptance")
    public AftersaleDtos.AftersaleResponse acceptReturn(@PathVariable String aftersaleNo,
                                                        @Valid @RequestBody(required = false)
                                                        AftersaleDtos.ReviewRequest request) {
        AuthenticatedUser admin = authContext.requireRole(UserRole.ADMIN);
        return aftersaleService.acceptReturn(admin.userId(), aftersaleNo,
                request == null ? null : request.note());
    }
}
