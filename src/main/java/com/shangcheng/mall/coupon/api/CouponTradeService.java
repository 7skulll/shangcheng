package com.shangcheng.mall.coupon.api;

import java.time.Instant;

public interface CouponTradeService {

    LockedCouponDiscount lockForOrder(long userId, long couponId, String orderNo, long subtotalFen, Instant now);

    int useLockedForOrder(String orderNo, Instant now);

    int releaseLockedForOrder(String orderNo, Instant now);
}
