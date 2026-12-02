package com.shangcheng.mall.coupon.web;

import java.time.Instant;

import com.shangcheng.mall.coupon.domain.CampaignStatus;
import com.shangcheng.mall.coupon.domain.UserCouponStatus;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public final class CouponDtos {

    private CouponDtos() {
    }

    public record CreateCampaignRequest(
            @NotBlank String name,
            @NotNull @Min(0) Long minSpendFen,
            @NotNull @Min(1) Long discountFen,
            @NotNull @Min(1) Integer totalCount,
            @NotNull Instant claimStartAt,
            @NotNull Instant claimEndAt,
            @NotNull Instant validFrom,
            @NotNull Instant validUntil) {
    }

    public record CampaignResponse(
            long campaignId,
            String name,
            long minSpendFen,
            long discountFen,
            int totalCount,
            int remainingCount,
            Instant claimStartAt,
            Instant claimEndAt,
            Instant validFrom,
            Instant validUntil,
            CampaignStatus status) {
    }

    public record UserCouponResponse(
            long couponId,
            long campaignId,
            long userId,
            UserCouponStatus status,
            long minSpendFen,
            long discountFen,
            Instant validFrom,
            Instant validUntil,
            String lockedOrderNo,
            Instant claimedAt,
            Instant lockedAt,
            Instant usedAt) {
    }
}
