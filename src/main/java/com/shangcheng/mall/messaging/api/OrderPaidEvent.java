package com.shangcheng.mall.messaging.api;

import java.time.Instant;

public record OrderPaidEvent(
        String eventId,
        String orderNo,
        long userId,
        long payAmount,
        Instant paidAt,
        Instant occurredAt) {
}
