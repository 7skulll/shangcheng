package com.shangcheng.mall.order.port;

import java.time.Instant;

public record OrderRefundedOutboxCommand(
        String eventId,
        String orderNo,
        String aftersaleNo,
        long userId,
        long refundAmount,
        Instant refundedAt,
        Instant occurredAt) {
}
