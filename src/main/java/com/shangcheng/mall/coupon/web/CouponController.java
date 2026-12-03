package com.shangcheng.mall.coupon.web;

import java.util.List;

import com.shangcheng.mall.coupon.service.CouponClaimCoordinator;
import com.shangcheng.mall.coupon.service.CouponService;
import com.shangcheng.mall.user.api.AuthContext;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/coupons")
public class CouponController {

    private final CouponService couponService;
    private final CouponClaimCoordinator claimCoordinator;
    private final AuthContext authContext;

    public CouponController(CouponService couponService,
                            CouponClaimCoordinator claimCoordinator,
                            AuthContext authContext) {
        this.couponService = couponService;
        this.claimCoordinator = claimCoordinator;
        this.authContext = authContext;
    }

    @GetMapping("/campaigns")
    public List<CouponDtos.CampaignResponse> listActiveCampaigns() {
        return couponService.listActiveCampaigns();
    }

    @PostMapping("/campaigns/{campaignId}/claim")
    @ResponseStatus(HttpStatus.CREATED)
    public CouponDtos.UserCouponResponse claimCoupon(@PathVariable long campaignId) {
        long userId = authContext.requireCurrentUserId();
        return claimCoordinator.claimCoupon(userId, campaignId);
    }

    @GetMapping("/my")
    public List<CouponDtos.UserCouponResponse> listMyCoupons() {
        long userId = authContext.requireCurrentUserId();
        return couponService.listUserCoupons(userId);
    }
}
