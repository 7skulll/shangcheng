package com.shangcheng.mall.messaging.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.shangcheng.mall.messaging.config.MessagingProperties;
import com.shangcheng.mall.messaging.domain.OutboxEventEntity;
import com.shangcheng.mall.messaging.mapper.OutboxEventMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class OutboxRelayService {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayService.class);
    private static final int MAX_ERROR_LENGTH = 500;

    private final OutboxEventMapper outboxEventMapper;
    private final OrderExpiryMessageSender messageSender;
    private final MessagingProperties properties;

    public OutboxRelayService(OutboxEventMapper outboxEventMapper,
                              OrderExpiryMessageSender messageSender,
                              MessagingProperties properties) {
        this.outboxEventMapper = outboxEventMapper;
        this.messageSender = messageSender;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${mall.messaging.relay-fixed-delay:PT2S}")
    public void scheduledRelay() {
        if (!properties.isRelayEnabled()) {
            return;
        }
        relayPendingBatch();
    }

    public int relayPendingBatch() {
        return relayPendingBatch(Instant.now());
    }

    public int relayPendingBatch(Instant now) {
        LocalDateTime nowUtc = toUtcLocalDateTime(now);
        List<OutboxEventEntity> batch = outboxEventMapper.findPendingBatch(nowUtc, properties.getRelayBatchSize());
        int sentCount = 0;
        for (OutboxEventEntity event : batch) {
            if (relaySingle(event, now)) {
                sentCount++;
            }
        }
        return sentCount;
    }

    public boolean relaySingle(OutboxEventEntity event, Instant now) {
        try {
            messageSender.send(event);
            LocalDateTime sentAt = toUtcLocalDateTime(Instant.now());
            outboxEventMapper.markSent(event.getId(), sentAt, sentAt);
            return true;
        } catch (Exception ex) {
            int currentRetries = event.getRetryCount() == null ? 0 : event.getRetryCount();
            Duration backoff = computeBackoff(currentRetries);
            LocalDateTime nextRetryAt = toUtcLocalDateTime(now.plus(backoff));
            LocalDateTime updatedAt = toUtcLocalDateTime(Instant.now());
            String error = truncateError(ex);
            outboxEventMapper.markRetry(event.getId(), nextRetryAt, error, updatedAt);
            log.warn("Failed to relay outbox eventId={}, orderNo={}, retryCount={}, nextRetryAt={}: {}",
                    event.getEventId(), event.getAggregateId(), currentRetries + 1, nextRetryAt, error);
            return false;
        }
    }

    private Duration computeBackoff(int currentRetries) {
        long shift = Math.min(currentRetries, 10);
        long millis = properties.getRelayInitialBackoff().toMillis() * (1L << shift);
        long maxMillis = properties.getRelayMaxBackoff().toMillis();
        return Duration.ofMillis(Math.min(millis, maxMillis));
    }

    private static String truncateError(Exception ex) {
        String msg = ex.getClass().getSimpleName() + ": " + (ex.getMessage() == null ? "" : ex.getMessage());
        return msg.length() <= MAX_ERROR_LENGTH ? msg : msg.substring(0, MAX_ERROR_LENGTH);
    }

    private static LocalDateTime toUtcLocalDateTime(Instant instant) {
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }
}
