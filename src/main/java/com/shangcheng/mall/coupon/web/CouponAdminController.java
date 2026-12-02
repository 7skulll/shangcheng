package com.shangcheng.mall.coupon.web;

import com.shangcheng.mall.coupon.service.CouponService;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.UserRole;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/coupons")
public class CouponAdminController {

    private final CouponService couponService;
    private final AuthContext authContext;

    public CouponAdminController(CouponService couponService, AuthContext authContext) {
        this.couponService = couponService;
        this.authContext = authContext;
    }

    @PostMapping("/campaigns")
    @ResponseStatus(HttpStatus.CREATED)
    public CouponDtos.CampaignResponse createCampaign(@Valid @RequestBody CouponDtos.CreateCampaignRequest request) {
        authContext.requireRole(UserRole.ADMIN);
        return couponService.createCampaign(request);
    }
}
