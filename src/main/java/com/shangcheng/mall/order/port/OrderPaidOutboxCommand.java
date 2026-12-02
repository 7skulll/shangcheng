package com.shangcheng.mall.order.port;

import java.time.Instant;

public record OrderPaidOutboxCommand(
        String eventId,
        String orderNo,
        long userId,
        long payAmount,
        Instant paidAt,
        Instant occurredAt) {
}
