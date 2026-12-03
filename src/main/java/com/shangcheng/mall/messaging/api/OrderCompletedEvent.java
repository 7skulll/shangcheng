package com.shangcheng.mall.messaging.api;

import java.time.Instant;

public record OrderCompletedEvent(
        String eventId,
        String orderNo,
        long userId,
        long payAmount,
        Instant completedAt,
        Instant occurredAt) {
}
