package com.shangcheng.mall.order.port;

import java.time.Instant;

public record OrderExpiryOutboxCommand(
        String eventId,
        String eventType,
        String orderNo,
        Instant occurredAt,
        Instant expireAt) {

    public static final String EVENT_TYPE = "OrderExpiryRequested";
}
