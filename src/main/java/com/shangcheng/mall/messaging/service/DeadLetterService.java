package com.shangcheng.mall.messaging.service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.shangcheng.mall.messaging.api.TradeEventHandler;
import com.shangcheng.mall.messaging.domain.DeadLetterStatus;
import com.shangcheng.mall.messaging.domain.MessagingException;
import com.shangcheng.mall.messaging.domain.MqDeadLetterEventEntity;
import com.shangcheng.mall.messaging.mapper.MqDeadLetterEventMapper;
import com.shangcheng.mall.messaging.web.DeadLetterDtos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class DeadLetterService {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterService.class);
    private static final int MAX_ERROR_LENGTH = 500;

    private final MqDeadLetterEventMapper deadLetterMapper;
    private final Map<String, TradeEventHandler> handlersByGroup;

    public DeadLetterService(MqDeadLetterEventMapper deadLetterMapper,
                             List<TradeEventHandler> handlers) {
        this.deadLetterMapper = deadLetterMapper;
        this.handlersByGroup = handlers.stream()
                .collect(Collectors.toMap(TradeEventHandler::consumerGroup, Function.identity()));
    }

    public MqDeadLetterEventEntity recordDeadLetter(String consumerGroup,
                                                    String topic,
                                                    String eventId,
                                                    String eventType,
                                                    String aggregateId,
                                                    String payload,
                                                    int failureCount,
                                                    Throwable cause) {
        LocalDateTime nowUtc = utcNow();
        String error = truncateError(cause);
        MqDeadLetterEventEntity existing = deadLetterMapper.findByGroupAndEventId(consumerGroup, eventId);
        if (existing != null) {
            existing.setFailureCount(Math.max(existing.getFailureCount() == null ? 0 : existing.getFailureCount(), failureCount));
            existing.setLastError(error);
            existing.setStatus(DeadLetterStatus.OPEN.name());
            existing.setPayload(payload);
            existing.setUpdatedAt(nowUtc);
            deadLetterMapper.updateById(existing);
            logAlert(existing);
            return existing;
        }

        MqDeadLetterEventEntity entity = new MqDeadLetterEventEntity();
        entity.setEventId(eventId);
        entity.setEventType(eventType);
        entity.setConsumerGroup(consumerGroup);
        entity.setTopic(topic);
        entity.setAggregateId(aggregateId);
        entity.setPayload(payload);
        entity.setFailureCount(Math.max(1, failureCount));
        entity.setLastError(error);
        entity.setStatus(DeadLetterStatus.OPEN.name());
        entity.setReplayCount(0);
        entity.setCreatedAt(nowUtc);
        entity.setUpdatedAt(nowUtc);
        deadLetterMapper.insert(entity);
        logAlert(entity);
        return entity;
    }

    public List<DeadLetterDtos.DeadLetterResponse> list(String status, String consumerGroup, int offset, int limit) {
        int safeOffset = Math.max(0, offset);
        int safeLimit = Math.min(Math.max(1, limit), 100);
        return deadLetterMapper.findByFilter(status, consumerGroup, safeOffset, safeLimit).stream()
                .map(DeadLetterService::toResponse)
                .toList();
    }

    public DeadLetterDtos.ReplayResult replayById(long id) {
        MqDeadLetterEventEntity entity = deadLetterMapper.selectById(id);
        if (entity == null) {
            throw MessagingException.notFound("DEAD_LETTER_NOT_FOUND", "Dead letter event not found: " + id);
        }
        return replayEntity(entity);
    }

    public DeadLetterDtos.BatchReplayResponse replayBatch(DeadLetterDtos.BatchReplayRequest request) {
        List<MqDeadLetterEventEntity> targets = new ArrayList<>();
        if (request != null && request.ids() != null && !request.ids().isEmpty()) {
            for (Long id : request.ids()) {
                if (id == null) {
                    continue;
                }
                MqDeadLetterEventEntity entity = deadLetterMapper.selectById(id);
                if (entity == null) {
                    throw MessagingException.notFound("DEAD_LETTER_NOT_FOUND", "Dead letter event not found: " + id);
                }
                targets.add(entity);
            }
        } else {
            String consumerGroup = request == null ? null : request.consumerGroup();
            int limit = (request == null || request.limit() == null) ? 20 : Math.min(Math.max(1, request.limit()), 100);
            targets.addAll(deadLetterMapper.findByFilter(DeadLetterStatus.OPEN.name(), consumerGroup, 0, limit));
        }

        List<DeadLetterDtos.ReplayResult> results = new ArrayList<>();
        int succeeded = 0;
        int failed = 0;
        for (MqDeadLetterEventEntity target : targets) {
            DeadLetterDtos.ReplayResult result = replayEntity(target);
            results.add(result);
            if (result.replayed()) {
                succeeded++;
            } else {
                failed++;
            }
        }
        return new DeadLetterDtos.BatchReplayResponse(targets.size(), succeeded, failed, results);
    }

    private DeadLetterDtos.ReplayResult replayEntity(MqDeadLetterEventEntity entity) {
        TradeEventHandler handler = handlersByGroup.get(entity.getConsumerGroup());
        if (handler == null) {
            throw MessagingException.conflict("CONSUMER_GROUP_HANDLER_NOT_FOUND",
                    "No handler registered for consumer group: " + entity.getConsumerGroup());
        }
        LocalDateTime nowUtc = utcNow();
        try {
            handler.handle(entity.getEventId(), entity.getEventType(), entity.getAggregateId(), entity.getPayload());
            deadLetterMapper.markReplayed(entity.getId(), nowUtc, nowUtc);
            MqDeadLetterEventEntity updated = deadLetterMapper.selectById(entity.getId());
            return new DeadLetterDtos.ReplayResult(
                    updated.getId(),
                    updated.getEventId(),
                    updated.getConsumerGroup(),
                    true,
                    updated.getStatus(),
                    updated.getReplayCount(),
                    null);
        } catch (Exception ex) {
            String error = truncateError(ex);
            deadLetterMapper.recordReplayFailure(entity.getId(), error, nowUtc);
            log.warn("Failed to replay dead letter id={}, consumerGroup={}, eventId={}: {}",
                    entity.getId(), entity.getConsumerGroup(), entity.getEventId(), error);
            MqDeadLetterEventEntity updated = deadLetterMapper.selectById(entity.getId());
            return new DeadLetterDtos.ReplayResult(
                    updated.getId(),
                    updated.getEventId(),
                    updated.getConsumerGroup(),
                    false,
                    updated.getStatus(),
                    updated.getReplayCount(),
                    error);
        }
    }

    private static void logAlert(MqDeadLetterEventEntity entity) {
        log.error("[DLQ_ALERT] consumerGroup={} topic={} eventId={} eventType={} aggregateId={} failureCount={} error={}",
                entity.getConsumerGroup(),
                entity.getTopic(),
                entity.getEventId(),
                entity.getEventType(),
                entity.getAggregateId(),
                entity.getFailureCount(),
                entity.getLastError());
    }

    private static DeadLetterDtos.DeadLetterResponse toResponse(MqDeadLetterEventEntity e) {
        return new DeadLetterDtos.DeadLetterResponse(
                e.getId(),
                e.getEventId(),
                e.getEventType(),
                e.getConsumerGroup(),
                e.getTopic(),
                e.getAggregateId(),
                e.getPayload(),
                e.getFailureCount(),
                e.getLastError(),
                e.getStatus(),
                e.getReplayCount(),
                e.getReplayedAt() == null ? null : e.getReplayedAt().toInstant(ZoneOffset.UTC),
                e.getCreatedAt() == null ? null : e.getCreatedAt().toInstant(ZoneOffset.UTC),
                e.getUpdatedAt() == null ? null : e.getUpdatedAt().toInstant(ZoneOffset.UTC));
    }

    public static String truncateError(Throwable ex) {
        if (ex == null) {
            return "Unknown error";
        }
        String msg = ex.getClass().getSimpleName() + ": " + (ex.getMessage() == null ? "" : ex.getMessage());
        return msg.length() <= MAX_ERROR_LENGTH ? msg : msg.substring(0, MAX_ERROR_LENGTH);
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(Instant.now().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }
}
