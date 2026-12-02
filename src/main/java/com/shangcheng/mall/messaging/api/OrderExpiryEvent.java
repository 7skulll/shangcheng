package com.shangcheng.mall.messaging.api;

import java.time.Instant;

public record OrderExpiryEvent(
        String eventId,
        String orderNo,
        Instant occurredAt,
        Instant expireAt) {

    public static final String EVENT_TYPE = "OrderExpiryRequested";
}
