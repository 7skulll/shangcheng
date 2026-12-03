package com.shangcheng.mall.order.port;

import java.time.Instant;

public record OrderCompletedOutboxCommand(
        String eventId,
        String orderNo,
        long userId,
        long payAmount,
        Instant completedAt,
        Instant occurredAt) {
}
