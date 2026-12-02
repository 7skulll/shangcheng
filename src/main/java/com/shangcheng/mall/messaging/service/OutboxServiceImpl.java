package com.shangcheng.mall.messaging.service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.messaging.api.OrderExpiryEvent;
import com.shangcheng.mall.messaging.api.OutboxCommand;
import com.shangcheng.mall.messaging.api.OutboxService;
import com.shangcheng.mall.messaging.domain.OutboxEventEntity;
import com.shangcheng.mall.messaging.domain.OutboxStatus;
import com.shangcheng.mall.messaging.mapper.OutboxEventMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OutboxServiceImpl implements OutboxService {

    private final OutboxEventMapper outboxEventMapper;
    private final ObjectMapper objectMapper;

    public OutboxServiceImpl(OutboxEventMapper outboxEventMapper, ObjectMapper objectMapper) {
        this.outboxEventMapper = outboxEventMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void saveInCurrentTransaction(OutboxCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("OutboxCommand must not be null");
        }
        if (command.eventId() == null || command.eventId().isBlank()) {
            throw new IllegalArgumentException("eventId must not be blank");
        }
        if (command.eventType() == null || command.eventType().isBlank()) {
            throw new IllegalArgumentException("eventType must not be blank");
        }
        if (command.orderNo() == null || command.orderNo().isBlank()) {
            throw new IllegalArgumentException("orderNo must not be blank");
        }
        if (command.occurredAt() == null || command.deliverAt() == null) {
            throw new IllegalArgumentException("occurredAt and deliverAt must not be null");
        }

        OrderExpiryEvent event = new OrderExpiryEvent(
                command.eventId(),
                command.orderNo(),
                command.occurredAt().truncatedTo(ChronoUnit.MILLIS),
                command.deliverAt().truncatedTo(ChronoUnit.MILLIS));
        String payload;
        try {
            payload = objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize outbox event payload", e);
        }

        LocalDateTime now = utcNow();
        OutboxEventEntity entity = new OutboxEventEntity();
        entity.setEventId(command.eventId());
        entity.setEventType(command.eventType());
        entity.setAggregateId(command.orderNo());
        entity.setPayload(payload);
        entity.setOccurredAt(toUtcLocalDateTime(event.occurredAt()));
        entity.setDeliverAt(toUtcLocalDateTime(event.expireAt()));
        entity.setStatus(OutboxStatus.PENDING.name());
        entity.setRetryCount(0);
        entity.setNextRetryAt(now);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        outboxEventMapper.insert(entity);
    }

    private static LocalDateTime utcNow() {
        return toUtcLocalDateTime(Instant.now());
    }

    private static LocalDateTime toUtcLocalDateTime(Instant instant) {
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }
}
