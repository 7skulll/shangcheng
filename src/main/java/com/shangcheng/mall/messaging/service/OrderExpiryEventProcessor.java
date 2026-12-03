package com.shangcheng.mall.messaging.service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import com.shangcheng.mall.messaging.api.OrderCloseActionResult;
import com.shangcheng.mall.messaging.api.OrderExpiryEvent;
import com.shangcheng.mall.messaging.api.OrderExpiryGateway;
import com.shangcheng.mall.messaging.mapper.MqConsumedEventMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderExpiryEventProcessor {

    public enum ConsumptionStatus {
        PROCESSED,
        DUPLICATE_IGNORED
    }

    public record ConsumptionOutcome(ConsumptionStatus status, OrderCloseActionResult closeResult) {
    }

    private final MqConsumedEventMapper consumedEventMapper;
    private final OrderExpiryGateway orderExpiryGateway;

    public OrderExpiryEventProcessor(MqConsumedEventMapper consumedEventMapper,
                                     OrderExpiryGateway orderExpiryGateway) {
        this.consumedEventMapper = consumedEventMapper;
        this.orderExpiryGateway = orderExpiryGateway;
    }

    public ConsumptionOutcome handleEvent(String consumerGroup, OrderExpiryEvent event) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        if (consumedEventMapper.countByGroupAndEventId(consumerGroup, event.eventId()) > 0) {
            return new ConsumptionOutcome(ConsumptionStatus.DUPLICATE_IGNORED, null);
        }
        OrderCloseActionResult result = orderExpiryGateway.closeExpiredOrder(event.orderNo(), now);
        if (result == OrderCloseActionResult.NOT_EXPIRED) {
            throw new IllegalStateException("Received expiry event before order expired: " + event.orderNo());
        }
        if (result == OrderCloseActionResult.PENDING_VERIFICATION) {
            throw new IllegalStateException("Order expiry pending channel verification: " + event.orderNo());
        }
        consumedEventMapper.insertIgnore(
                consumerGroup,
                event.eventId(),
                OrderExpiryEvent.EVENT_TYPE,
                event.orderNo(),
                LocalDateTime.ofInstant(now, ZoneOffset.UTC));
        return new ConsumptionOutcome(ConsumptionStatus.PROCESSED, result);
    }
}
