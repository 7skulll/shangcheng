package com.shangcheng.mall.messaging.api;

import java.time.Instant;

public record BusinessOutboxCommand(
        String eventId,
        String eventType,
        String aggregateId,
        String payload,
        Instant occurredAt) {
}
