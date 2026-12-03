package com.shangcheng.mall.messaging.api;

import java.time.Instant;

public record OrderRefundedEvent(
        String eventId,
        String orderNo,
        String aftersaleNo,
        long userId,
        long refundAmount,
        Instant refundedAt,
        Instant occurredAt) {
}
