package com.shangcheng.mall.points.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.messaging.api.OrderCompletedEvent;
import com.shangcheng.mall.messaging.api.OrderRefundedEvent;
import com.shangcheng.mall.messaging.api.TradeEventHandler;
import com.shangcheng.mall.messaging.api.TradeEventTypes;
import com.shangcheng.mall.messaging.config.MessagingProperties;
import org.springframework.stereotype.Component;

@Component
public class PointsEventHandler implements TradeEventHandler {

    private final MessagingProperties properties;
    private final ObjectMapper objectMapper;
    private final PointsService pointsService;

    public PointsEventHandler(MessagingProperties properties,
                              ObjectMapper objectMapper,
                              PointsService pointsService) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.pointsService = pointsService;
    }

    @Override
    public String consumerGroup() {
        return properties.getPointsConsumerGroup();
    }

    @Override
    public boolean supports(String eventType) {
        return TradeEventTypes.ORDER_COMPLETED.equals(eventType)
                || TradeEventTypes.ORDER_REFUNDED.equals(eventType);
    }

    @Override
    public void handle(String eventId, String eventType, String aggregateId, String payload) throws Exception {
        if (TradeEventTypes.ORDER_COMPLETED.equals(eventType)) {
            OrderCompletedEvent event = objectMapper.readValue(payload, OrderCompletedEvent.class);
            pointsService.handleOrderCompleted(consumerGroup(), event);
        } else if (TradeEventTypes.ORDER_REFUNDED.equals(eventType)) {
            OrderRefundedEvent event = objectMapper.readValue(payload, OrderRefundedEvent.class);
            pointsService.handleOrderRefunded(consumerGroup(), event);
        }
    }
}
