package com.shangcheng.mall.order.api;

import java.time.Instant;

import com.shangcheng.mall.order.domain.OrderStatus;

public record OrderFulfillmentResult(
        String orderNo,
        OrderStatus status,
        OrderFulfillmentOutcome outcome,
        Instant transitionedAt) {
}
