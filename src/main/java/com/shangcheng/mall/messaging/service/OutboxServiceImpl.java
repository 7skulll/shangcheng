package com.shangcheng.mall.messaging.service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.messaging.api.BusinessOutboxCommand;
import com.shangcheng.mall.messaging.api.OrderExpiryEvent;
import com.shangcheng.mall.messaging.api.OutboxCommand;
import com.shangcheng.mall.messaging.api.OutboxService;
import com.shangcheng.mall.messaging.config.MessagingProperties;
import com.shangcheng.mall.messaging.domain.OutboxEventEntity;
import com.shangcheng.mall.messaging.domain.OutboxMessageType;
import com.shangcheng.mall.messaging.domain.OutboxStatus;
import com.shangcheng.mall.messaging.mapper.OutboxEventMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OutboxServiceImpl implements OutboxService {

    private final OutboxEventMapper outboxEventMapper;
    private final ObjectMapper objectMapper;
    private final MessagingProperties properties;

    public OutboxServiceImpl(OutboxEventMapper outboxEventMapper,
                             ObjectMapper objectMapper,
                             MessagingProperties properties) {
        this.outboxEventMapper = outboxEventMapper;
        this.objectMapper = objectMapper;
        this.properties = properties;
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
        entity.setTopic(properties.getOrderExpiryTopic());
        entity.setMessageType(OutboxMessageType.DELAY.name());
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

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void saveBusinessEventInCurrentTransaction(BusinessOutboxCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("BusinessOutboxCommand must not be null");
        }
        if (command.eventId() == null || command.eventId().isBlank()) {
            throw new IllegalArgumentException("eventId must not be blank");
        }
        if (command.eventType() == null || command.eventType().isBlank()) {
            throw new IllegalArgumentException("eventType must not be blank");
        }
        if (command.aggregateId() == null || command.aggregateId().isBlank()) {
            throw new IllegalArgumentException("aggregateId must not be blank");
        }
        if (command.payload() == null || command.payload().isBlank()) {
            throw new IllegalArgumentException("payload must not be blank");
        }
        if (command.occurredAt() == null) {
            throw new IllegalArgumentException("occurredAt must not be null");
        }

        LocalDateTime now = utcNow();
        LocalDateTime occurredAt = toUtcLocalDateTime(command.occurredAt());
        OutboxEventEntity entity = new OutboxEventEntity();
        entity.setEventId(command.eventId());
        entity.setEventType(command.eventType());
        entity.setAggregateId(command.aggregateId());
        entity.setTopic(properties.getTradeEventsTopic());
        entity.setMessageType(OutboxMessageType.NORMAL.name());
        entity.setPayload(command.payload());
        entity.setOccurredAt(occurredAt);
        entity.setDeliverAt(occurredAt);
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
