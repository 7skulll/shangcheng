package com.shangcheng.mall;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.rocketmq.client.apis.ClientConfiguration;
import org.apache.rocketmq.client.apis.ClientServiceProvider;
import org.apache.rocketmq.client.apis.consumer.FilterExpression;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.apache.rocketmq.client.apis.consumer.SimpleConsumer;
import org.apache.rocketmq.client.apis.message.MessageBuilder;
import org.apache.rocketmq.client.apis.producer.Producer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.fail;

@EnabledIfEnvironmentVariable(named = "MALL_ROCKETMQ_PROBE", matches = "true")
class RocketMqProbeTest {

    @Test
    void sendsAndReceivesNormalAndDelayedMessages() throws Exception {
        ClientServiceProvider provider = ClientServiceProvider.loadService();
        String endpoint = System.getenv().getOrDefault("MALL_ROCKETMQ_ENDPOINT", "127.0.0.1:18081");
        ClientConfiguration configuration = ClientConfiguration.newBuilder()
                .setEndpoints(endpoint)
                .enableSsl(false)
                .setRequestTimeout(Duration.ofSeconds(5))
                .build();

        verifyRoundTrip(provider, configuration, "mall_probe_normal", Duration.ZERO);
        verifyRoundTrip(provider, configuration, "mall_probe_delay", Duration.ofSeconds(8));
    }

    private void verifyRoundTrip(ClientServiceProvider provider, ClientConfiguration configuration,
                                 String topic, Duration delay) throws Exception {
        try (Producer producer = provider.newProducerBuilder()
                     .setClientConfiguration(configuration)
                     .setTopics(topic)
                     .build();
             SimpleConsumer consumer = provider.newSimpleConsumerBuilder()
                     .setClientConfiguration(configuration)
                     .setConsumerGroup(topic + "_group")
                     .setSubscriptionExpressions(Map.of(topic, FilterExpression.SUB_ALL))
                     .setAwaitDuration(Duration.ofSeconds(2))
                     .build()) {
            String key = UUID.randomUUID().toString();
            Instant deliverAt = Instant.now().plus(delay);
            MessageBuilder message = provider.newMessageBuilder()
                    .setTopic(topic)
                    .setKeys(key)
                    .setBody(new byte[] {1});
            if (!delay.isZero()) {
                message.setDeliveryTimestamp(deliverAt.toEpochMilli());
            }
            producer.send(message.build());

            Instant deadline = deliverAt.plusSeconds(35);
            while (Instant.now().isBefore(deadline)) {
                List<MessageView> messages = consumer.receive(16, Duration.ofSeconds(15));
                Instant receivedAt = Instant.now();
                for (MessageView received : messages) {
                    consumer.ack(received);
                    if (received.getKeys().contains(key)) {
                        assertFalse(receivedAt.isBefore(deliverAt.minusMillis(1)),
                                "Message arrived before its delivery timestamp");
                        return;
                    }
                }
            }
            fail("Timed out receiving " + topic + " with key " + key);
        }
    }
}
