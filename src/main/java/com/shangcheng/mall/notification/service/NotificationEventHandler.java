package com.shangcheng.mall.notification.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.messaging.api.OrderCompletedEvent;
import com.shangcheng.mall.messaging.api.OrderPaidEvent;
import com.shangcheng.mall.messaging.api.OrderRefundedEvent;
import com.shangcheng.mall.messaging.api.TradeEventHandler;
import com.shangcheng.mall.messaging.api.TradeEventTypes;
import com.shangcheng.mall.messaging.config.MessagingProperties;
import org.springframework.stereotype.Component;

@Component
public class NotificationEventHandler implements TradeEventHandler {

    private final MessagingProperties properties;
    private final ObjectMapper objectMapper;
    private final NotificationService notificationService;

    public NotificationEventHandler(MessagingProperties properties,
                                    ObjectMapper objectMapper,
                                    NotificationService notificationService) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.notificationService = notificationService;
    }

    @Override
    public String consumerGroup() {
        return properties.getNotificationConsumerGroup();
    }

    @Override
    public boolean supports(String eventType) {
        return TradeEventTypes.ORDER_PAID.equals(eventType)
                || TradeEventTypes.ORDER_COMPLETED.equals(eventType)
                || TradeEventTypes.ORDER_REFUNDED.equals(eventType);
    }

    @Override
    public void handle(String eventId, String eventType, String aggregateId, String payload) throws Exception {
        if (TradeEventTypes.ORDER_PAID.equals(eventType)) {
            OrderPaidEvent event = objectMapper.readValue(payload, OrderPaidEvent.class);
            notificationService.deliver(
                    consumerGroup(), event.eventId(), eventType, event.orderNo(), event.userId(), payload);
        } else if (TradeEventTypes.ORDER_COMPLETED.equals(eventType)) {
            OrderCompletedEvent event = objectMapper.readValue(payload, OrderCompletedEvent.class);
            notificationService.deliver(
                    consumerGroup(), event.eventId(), eventType, event.orderNo(), event.userId(), payload);
        } else if (TradeEventTypes.ORDER_REFUNDED.equals(eventType)) {
            OrderRefundedEvent event = objectMapper.readValue(payload, OrderRefundedEvent.class);
            notificationService.deliver(
                    consumerGroup(), event.eventId(), eventType, event.orderNo(), event.userId(), payload);
        }
    }
}
