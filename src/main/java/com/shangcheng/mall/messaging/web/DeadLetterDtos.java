package com.shangcheng.mall.messaging.web;

import java.time.Instant;
import java.util.List;

public final class DeadLetterDtos {

    private DeadLetterDtos() {
    }

    public record DeadLetterResponse(
            long id,
            String eventId,
            String eventType,
            String consumerGroup,
            String topic,
            String aggregateId,
            String payload,
            int failureCount,
            String lastError,
            String status,
            int replayCount,
            Instant replayedAt,
            Instant createdAt,
            Instant updatedAt) {
    }

    public record ReplayResult(
            long id,
            String eventId,
            String consumerGroup,
            boolean replayed,
            String status,
            int replayCount,
            String error) {
    }

    public record BatchReplayRequest(
            List<Long> ids,
            String consumerGroup,
            Integer limit) {
    }

    public record BatchReplayResponse(
            int total,
            int succeeded,
            int failed,
            List<ReplayResult> results) {
    }
}
