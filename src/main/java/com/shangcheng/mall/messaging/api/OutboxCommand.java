package com.shangcheng.mall.messaging.api;

import java.time.Instant;

public record OutboxCommand(
        String eventId,
        String eventType,
        String orderNo,
        Instant occurredAt,
        Instant deliverAt) {

    public static OutboxCommand orderExpiryRequested(String eventId, String orderNo, Instant occurredAt, Instant expireAt) {
        return new OutboxCommand(eventId, OrderExpiryEvent.EVENT_TYPE, orderNo, occurredAt, expireAt);
    }
}
