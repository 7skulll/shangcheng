package com.shangcheng.mall.messaging.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;

import com.shangcheng.mall.messaging.config.MessagingProperties;
import com.shangcheng.mall.messaging.domain.OutboxEventEntity;
import com.shangcheng.mall.messaging.domain.OutboxMessageType;
import jakarta.annotation.PreDestroy;
import org.apache.rocketmq.client.apis.ClientConfiguration;
import org.apache.rocketmq.client.apis.ClientException;
import org.apache.rocketmq.client.apis.ClientServiceProvider;
import org.apache.rocketmq.client.apis.message.Message;
import org.apache.rocketmq.client.apis.message.MessageBuilder;
import org.apache.rocketmq.client.apis.producer.Producer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class RocketMqOrderExpiryMessageSender implements OrderExpiryMessageSender {

    private static final Logger log = LoggerFactory.getLogger(RocketMqOrderExpiryMessageSender.class);

    private final MessagingProperties properties;
    private final String endpoint;
    private final Object lock = new Object();
    private volatile Producer producer;

    public RocketMqOrderExpiryMessageSender(
            MessagingProperties properties,
            @Value("${mall.rocketmq.endpoint:127.0.0.1:18081}") String endpoint) {
        this.properties = properties;
        this.endpoint = endpoint;
    }

    @Override
    public void send(OutboxEventEntity event) throws Exception {
        ClientServiceProvider provider = ClientServiceProvider.loadService();
        boolean normal = OutboxMessageType.NORMAL.name().equalsIgnoreCase(event.getMessageType());
        String targetTopic = (event.getTopic() != null && !event.getTopic().isBlank())
                ? event.getTopic()
                : (normal ? properties.getTradeEventsTopic() : properties.getOrderExpiryTopic());

        MessageBuilder builder = provider.newMessageBuilder()
                .setTopic(targetTopic)
                .setKeys(event.getEventId())
                .addProperty("eventId", event.getEventId())
                .addProperty("eventType", event.getEventType())
                .addProperty("orderNo", event.getAggregateId())
                .setBody(event.getPayload().getBytes(StandardCharsets.UTF_8));

        if (!normal) {
            Instant now = Instant.now();
            Instant deliverAt = event.getDeliverAt().toInstant(ZoneOffset.UTC);
            long deliveryTimestamp = deliverAt.isAfter(now) ? deliverAt.toEpochMilli() : now.toEpochMilli();
            builder.setDeliveryTimestamp(deliveryTimestamp);
        }

        Message message = builder.build();
        try {
            getOrCreateProducer(provider).send(message);
        } catch (Exception ex) {
            resetProducer();
            throw ex;
        }
    }

    private Producer getOrCreateProducer(ClientServiceProvider provider) throws ClientException {
        Producer current = this.producer;
        if (current != null) {
            return current;
        }
        synchronized (lock) {
            if (this.producer == null) {
                ClientConfiguration config = ClientConfiguration.newBuilder()
                        .setEndpoints(endpoint)
                        .enableSsl(false)
                        .setRequestTimeout(properties.getRocketmqRequestTimeout())
                        .build();
                this.producer = provider.newProducerBuilder()
                        .setClientConfiguration(config)
                        .setTopics(properties.getOrderExpiryTopic(), properties.getTradeEventsTopic())
                        .build();
            }
            return this.producer;
        }
    }

    public void resetProducer() {
        synchronized (lock) {
            Producer current = this.producer;
            this.producer = null;
            if (current != null) {
                try {
                    current.close();
                } catch (IOException e) {
                    log.debug("Failed to close RocketMQ producer cleanly", e);
                }
            }
        }
    }

    @PreDestroy
    public void destroy() {
        resetProducer();
    }
}
