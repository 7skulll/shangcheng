package com.shangcheng.mall.messaging.service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.messaging.api.OrderExpiryEvent;
import com.shangcheng.mall.messaging.config.MessagingProperties;
import org.apache.rocketmq.client.apis.ClientConfiguration;
import org.apache.rocketmq.client.apis.ClientException;
import org.apache.rocketmq.client.apis.ClientServiceProvider;
import org.apache.rocketmq.client.apis.consumer.FilterExpression;
import org.apache.rocketmq.client.apis.consumer.SimpleConsumer;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

@Component
public class OrderExpiryConsumer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(OrderExpiryConsumer.class);

    private final MessagingProperties properties;
    private final String endpoint;
    private final ObjectMapper objectMapper;
    private final OrderExpiryEventProcessor eventProcessor;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Object consumerLock = new Object();

    private volatile SimpleConsumer consumer;
    private volatile Thread workerThread;

    public OrderExpiryConsumer(MessagingProperties properties,
                               @Value("${mall.rocketmq.endpoint:127.0.0.1:18081}") String endpoint,
                               ObjectMapper objectMapper,
                               OrderExpiryEventProcessor eventProcessor) {
        this.properties = properties;
        this.endpoint = endpoint;
        this.objectMapper = objectMapper;
        this.eventProcessor = eventProcessor;
    }

    @Override
    public void start() {
        if (!properties.isConsumerEnabled()) {
            return;
        }
        if (running.compareAndSet(false, true)) {
            Thread thread = new Thread(this::pollLoop, "order-expiry-mq-consumer");
            thread.setDaemon(true);
            this.workerThread = thread;
            thread.start();
        }
    }

    @Override
    public void stop() {
        if (running.compareAndSet(true, false)) {
            Thread thread = this.workerThread;
            if (thread != null) {
                thread.interrupt();
            }
        }
        resetConsumer();
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    private void pollLoop() {
        while (running.get()) {
            try {
                pollOnce(16);
            } catch (Exception ex) {
                if (!running.get()) {
                    break;
                }
                log.warn("OrderExpiryConsumer poll failed, resetting consumer and retrying", ex);
                resetConsumer();
                try {
                    Thread.sleep(1000L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    public int pollOnce(int maxMessages) throws Exception {
        SimpleConsumer simpleConsumer = getOrCreateConsumer();
        List<MessageView> views = simpleConsumer.receive(maxMessages, properties.getConsumerInvisibleDuration());
        int acked = 0;
        for (MessageView view : views) {
            try {
                String json = readBody(view);
                OrderExpiryEvent event = objectMapper.readValue(json, OrderExpiryEvent.class);
                eventProcessor.handleEvent(properties.getOrderExpiryConsumerGroup(), event);
                simpleConsumer.ack(view);
                acked++;
            } catch (Exception ex) {
                log.warn("Failed to process order expiry messageId={}; skipping ack for redelivery",
                        view.getMessageId(), ex);
            }
        }
        return acked;
    }

    private SimpleConsumer getOrCreateConsumer() throws ClientException {
        SimpleConsumer current = this.consumer;
        if (current != null) {
            return current;
        }
        synchronized (consumerLock) {
            if (this.consumer == null) {
                ClientServiceProvider provider = ClientServiceProvider.loadService();
                ClientConfiguration config = ClientConfiguration.newBuilder()
                        .setEndpoints(endpoint)
                        .enableSsl(false)
                        .setRequestTimeout(properties.getRocketmqRequestTimeout())
                        .build();
                this.consumer = provider.newSimpleConsumerBuilder()
                        .setClientConfiguration(config)
                        .setConsumerGroup(properties.getOrderExpiryConsumerGroup())
                        .setSubscriptionExpressions(Map.of(properties.getOrderExpiryTopic(), FilterExpression.SUB_ALL))
                        .setAwaitDuration(properties.getConsumerAwaitDuration())
                        .build();
            }
            return this.consumer;
        }
    }

    public void resetConsumer() {
        synchronized (consumerLock) {
            SimpleConsumer current = this.consumer;
            this.consumer = null;
            if (current != null) {
                try {
                    current.close();
                } catch (IOException e) {
                    log.debug("Failed to close RocketMQ SimpleConsumer cleanly", e);
                }
            }
        }
    }

    private static String readBody(MessageView view) {
        ByteBuffer buffer = view.getBody();
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
