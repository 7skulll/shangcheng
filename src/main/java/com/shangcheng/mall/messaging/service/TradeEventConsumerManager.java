package com.shangcheng.mall.messaging.service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.messaging.api.TradeEventHandler;
import com.shangcheng.mall.messaging.config.MessagingProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

@Component
public class TradeEventConsumerManager implements SmartLifecycle {

    private final MessagingProperties properties;
    private final Map<String, TradeEventConsumer> consumersByGroup = new LinkedHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(false);

    public TradeEventConsumerManager(List<TradeEventHandler> handlers,
                                     MessagingProperties properties,
                                     @Value("${mall.rocketmq.endpoint:127.0.0.1:18081}") String endpoint,
                                     ObjectMapper objectMapper,
                                     DeadLetterService deadLetterService) {
        this.properties = properties;
        for (TradeEventHandler handler : handlers) {
            consumersByGroup.put(
                    handler.consumerGroup(),
                    new TradeEventConsumer(handler, properties, endpoint, objectMapper, deadLetterService));
        }
    }

    @Override
    public void start() {
        if (!properties.isConsumerEnabled()) {
            return;
        }
        if (running.compareAndSet(false, true)) {
            for (TradeEventConsumer consumer : consumersByGroup.values()) {
                consumer.start();
            }
        }
    }

    @Override
    public void stop() {
        if (running.compareAndSet(true, false)) {
            for (TradeEventConsumer consumer : consumersByGroup.values()) {
                consumer.stop();
            }
        } else {
            for (TradeEventConsumer consumer : consumersByGroup.values()) {
                consumer.resetConsumer();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    public TradeEventConsumer getConsumer(String consumerGroup) {
        TradeEventConsumer consumer = consumersByGroup.get(consumerGroup);
        if (consumer == null) {
            throw new IllegalArgumentException("No TradeEventConsumer registered for group: " + consumerGroup);
        }
        return consumer;
    }

    public Collection<TradeEventConsumer> getAllConsumers() {
        return consumersByGroup.values();
    }
}
