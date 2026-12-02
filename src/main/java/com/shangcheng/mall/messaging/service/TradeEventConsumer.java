package com.shangcheng.mall.messaging.service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.messaging.api.TradeEventHandler;
import com.shangcheng.mall.messaging.config.MessagingProperties;
import org.apache.rocketmq.client.apis.ClientConfiguration;
import org.apache.rocketmq.client.apis.ClientException;
import org.apache.rocketmq.client.apis.ClientServiceProvider;
import org.apache.rocketmq.client.apis.consumer.FilterExpression;
import org.apache.rocketmq.client.apis.consumer.SimpleConsumer;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TradeEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(TradeEventConsumer.class);

    private final TradeEventHandler handler;
    private final MessagingProperties properties;
    private final String endpoint;
    private final ObjectMapper objectMapper;
    private final DeadLetterService deadLetterService;
    private final ConsumerRateLimiter rateLimiter;
    private final ConcurrentHashMap<String, AtomicInteger> consecutiveFailures = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Object consumerLock = new Object();

    private volatile SimpleConsumer consumer;
    private volatile Thread workerThread;

    public TradeEventConsumer(TradeEventHandler handler,
                              MessagingProperties properties,
                              String endpoint,
                              ObjectMapper objectMapper,
                              DeadLetterService deadLetterService) {
        this.handler = handler;
        this.properties = properties;
        this.endpoint = endpoint;
        this.objectMapper = objectMapper;
        this.deadLetterService = deadLetterService;
        this.rateLimiter = new ConsumerRateLimiter(properties::getTradeConsumerRateLimitPerSecond);
    }

    public String consumerGroup() {
        return handler.consumerGroup();
    }

    public void start() {
        if (running.compareAndSet(false, true)) {
            Thread thread = new Thread(this::pollLoop, "trade-event-consumer-" + handler.consumerGroup());
            thread.setDaemon(true);
            this.workerThread = thread;
            thread.start();
        }
    }

    public void stop() {
        if (running.compareAndSet(true, false)) {
            Thread thread = this.workerThread;
            if (thread != null) {
                thread.interrupt();
            }
        }
        resetConsumer();
    }

    public boolean isRunning() {
        return running.get();
    }

    private void pollLoop() {
        while (running.get()) {
            try {
                pollOnce(properties.getTradeConsumerBatchSize());
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ex) {
                if (!running.get()) {
                    break;
                }
                log.warn("TradeEventConsumer [{}] poll failed, resetting consumer and retrying",
                        handler.consumerGroup(), ex);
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
            rateLimiter.acquire();
            String payload = readBody(view);
            Map<String, String> props = view.getProperties();
            String eventId = resolveProperty(props, "eventId", payload, "eventId");
            String eventType = resolveProperty(props, "eventType", payload, "eventType");
            String aggregateId = resolveProperty(props, "orderNo", payload, "orderNo");
            if (eventId == null || eventId.isBlank()) {
                eventId = view.getMessageId().toString();
            }
            if (aggregateId == null || aggregateId.isBlank()) {
                aggregateId = eventId;
            }
            if (eventType == null || !handler.supports(eventType)) {
                simpleConsumer.ack(view);
                acked++;
                continue;
            }
            boolean shouldAck = processEvent(eventId, eventType, aggregateId, payload, view.getDeliveryAttempt());
            if (shouldAck) {
                simpleConsumer.ack(view);
                acked++;
            }
        }
        return acked;
    }

    /**
     * Processes a single event with rate limiting already applied by caller (or directly for tests).
     * Returns true if the message should be acked (either succeeded or moved to DLQ).
     */
    public boolean processEvent(String eventId,
                                String eventType,
                                String aggregateId,
                                String payload,
                                int deliveryAttempt) {
        try {
            handler.handle(eventId, eventType, aggregateId, payload);
            consecutiveFailures.remove(eventId);
            return true;
        } catch (Exception ex) {
            int localFailures = consecutiveFailures
                    .computeIfAbsent(eventId, k -> new AtomicInteger(0))
                    .incrementAndGet();
            int attempts = Math.max(localFailures, Math.max(1, deliveryAttempt));
            int maxRetries = Math.max(1, properties.getTradeConsumerMaxRetries());
            if (attempts >= maxRetries) {
                deadLetterService.recordDeadLetter(
                        handler.consumerGroup(),
                        properties.getTradeEventsTopic(),
                        eventId,
                        eventType,
                        aggregateId,
                        payload,
                        attempts,
                        ex);
                consecutiveFailures.remove(eventId);
                return true;
            }
            log.warn("TradeEventConsumer [{}] failed eventId={} eventType={} attempt={}/{}; skipping ack for retry",
                    handler.consumerGroup(), eventId, eventType, attempts, maxRetries, ex);
            return false;
        }
    }

    public void resetRateLimiter() {
        rateLimiter.reset();
    }

    public void resetFailureCounters() {
        consecutiveFailures.clear();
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
                        .setConsumerGroup(handler.consumerGroup())
                        .setSubscriptionExpressions(Map.of(properties.getTradeEventsTopic(), FilterExpression.SUB_ALL))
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
                    log.debug("Failed to close RocketMQ TradeEventConsumer [{}] cleanly", handler.consumerGroup(), e);
                }
            }
        }
    }

    private String resolveProperty(Map<String, String> props, String propKey, String json, String jsonKey) {
        if (props != null) {
            String value = props.get(propKey);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode field = root.get(jsonKey);
            if (field != null && !field.isNull()) {
                return field.asText();
            }
        } catch (Exception ignored) {
            // Fall through to null
        }
        return null;
    }

    private static String readBody(MessageView view) {
        ByteBuffer buffer = view.getBody();
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
