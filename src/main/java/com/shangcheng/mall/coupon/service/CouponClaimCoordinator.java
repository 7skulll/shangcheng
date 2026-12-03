package com.shangcheng.mall.coupon.service;

import com.shangcheng.mall.coupon.web.CouponDtos;
import com.shangcheng.mall.governance.config.GovernanceProperties;
import com.shangcheng.mall.governance.lock.DistributedLockExecutor;
import org.springframework.stereotype.Service;

/**
 * Non-transactional outer coordinator for coupon claiming.
 * Ensures Redisson distributed lock is acquired BEFORE CouponService#claimCoupon starts its DB transaction
 * and released AFTER the transaction has committed.
 */
@Service
public class CouponClaimCoordinator {

    private final CouponService couponService;
    private final DistributedLockExecutor lockExecutor;
    private final GovernanceProperties governanceProperties;

    public CouponClaimCoordinator(CouponService couponService,
                                  DistributedLockExecutor lockExecutor,
                                  GovernanceProperties governanceProperties) {
        this.couponService = couponService;
        this.lockExecutor = lockExecutor;
        this.governanceProperties = governanceProperties;
    }

    public CouponDtos.UserCouponResponse claimCoupon(long userId, long campaignId) {
        String lockKey = "coupon:claim:" + campaignId;
        boolean enabled = governanceProperties.getLock().isCouponClaimEnabled();
        return lockExecutor.executeWithLock(lockKey, enabled, () -> couponService.claimCoupon(userId, campaignId));
    }
}
