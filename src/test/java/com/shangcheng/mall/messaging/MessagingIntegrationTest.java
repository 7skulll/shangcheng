package com.shangcheng.mall.messaging;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import com.shangcheng.mall.messaging.api.ExpiredOrderSummary;
import com.shangcheng.mall.messaging.api.OrderCloseActionResult;
import com.shangcheng.mall.messaging.api.OrderExpiryEvent;
import com.shangcheng.mall.messaging.api.OrderExpiryGateway;
import com.shangcheng.mall.messaging.api.OutboxCommand;
import com.shangcheng.mall.messaging.api.OutboxService;
import com.shangcheng.mall.messaging.config.MessagingProperties;
import com.shangcheng.mall.messaging.domain.OutboxEventEntity;
import com.shangcheng.mall.messaging.domain.OutboxStatus;
import com.shangcheng.mall.messaging.mapper.MqConsumedEventMapper;
import com.shangcheng.mall.messaging.mapper.OutboxEventMapper;
import com.shangcheng.mall.messaging.service.OrderExpiryConsumer;
import com.shangcheng.mall.messaging.service.OrderExpiryEventProcessor;
import com.shangcheng.mall.messaging.service.OrderExpiryMessageSender;
import com.shangcheng.mall.messaging.service.OrderExpiryScanService;
import com.shangcheng.mall.messaging.service.OutboxRelayService;
import com.shangcheng.mall.messaging.service.RocketMqOrderExpiryMessageSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class MessagingIntegrationTest {

    @TestConfiguration
    static class StubGatewayConfig {

        @Bean
        @Primary
        RecordingOrderExpiryGateway recordingOrderExpiryGateway() {
            return new RecordingOrderExpiryGateway();
        }
    }

    static class RecordingOrderExpiryGateway implements OrderExpiryGateway {
        private final Map<String, AtomicInteger> closeCounts = new ConcurrentHashMap<>();
        private final Map<String, Instant> closeTimestamps = new ConcurrentHashMap<>();
        private final List<ExpiredOrderSummary> expiredOrders = new ArrayList<>();
        private OrderCloseActionResult closeResult = OrderCloseActionResult.CLOSED;

        void reset() {
            closeCounts.clear();
            closeTimestamps.clear();
            expiredOrders.clear();
            closeResult = OrderCloseActionResult.CLOSED;
        }

        void seedExpiredOrders(List<ExpiredOrderSummary> orders) {
            expiredOrders.clear();
            expiredOrders.addAll(orders);
            expiredOrders.sort(Comparator.comparing(ExpiredOrderSummary::expireAt)
                    .thenComparing(ExpiredOrderSummary::orderNo));
        }

        int closeCount(String orderNo) {
            AtomicInteger c = closeCounts.get(orderNo);
            return c == null ? 0 : c.get();
        }

        Instant closedAt(String orderNo) {
            return closeTimestamps.get(orderNo);
        }

        @Override
        public OrderCloseActionResult closeExpiredOrder(String orderNo, Instant now) {
            closeCounts.computeIfAbsent(orderNo, k -> new AtomicInteger()).incrementAndGet();
            closeTimestamps.putIfAbsent(orderNo, now);
            return closeResult;
        }

        @Override
        public List<ExpiredOrderSummary> findExpiredPendingOrders(Instant now,
                                                                  Instant afterExpireAt,
                                                                  String afterOrderNo,
                                                                  int limit) {
            return expiredOrders.stream()
                    .filter(o -> !o.expireAt().isAfter(now))
                    .filter(o -> afterExpireAt == null
                            || o.expireAt().isAfter(afterExpireAt)
                            || (o.expireAt().equals(afterExpireAt) && o.orderNo().compareTo(afterOrderNo) > 0))
                    .limit(limit)
                    .toList();
        }
    }

    @Autowired
    private OutboxService outboxService;

    @Autowired
    private OutboxEventMapper outboxEventMapper;

    @Autowired
    private MqConsumedEventMapper consumedEventMapper;

    @Autowired
    private OutboxRelayService outboxRelayService;

    @Autowired
    private RocketMqOrderExpiryMessageSender realSender;

    @Autowired
    private OrderExpiryConsumer orderExpiryConsumer;

    @Autowired
    private OrderExpiryEventProcessor eventProcessor;

    @Autowired
    private OrderExpiryScanService orderExpiryScanService;

    @Autowired
    private MessagingProperties messagingProperties;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private RecordingOrderExpiryGateway gateway;

    @BeforeEach
    void setUp() {
        gateway.reset();
    }

    @Test
    void earlyDeliveryRollsBackConsumptionSoTheSameEventCanBeRetried() {
        String group = messagingProperties.getOrderExpiryConsumerGroup();
        Instant now = Instant.now();
        OrderExpiryEvent event = new OrderExpiryEvent(
                "evt-early-" + UUID.randomUUID(), "ORD-EARLY", now, now.plusSeconds(10));
        gateway.closeResult = OrderCloseActionResult.NOT_EXPIRED;

        assertThatThrownBy(() -> eventProcessor.handleEvent(group, event))
                .isInstanceOf(IllegalStateException.class);
        assertThat(consumedEventMapper.countByGroupAndEventId(group, event.eventId())).isZero();

        gateway.closeResult = OrderCloseActionResult.CLOSED;
        assertThat(eventProcessor.handleEvent(group, event).closeResult()).isEqualTo(OrderCloseActionResult.CLOSED);
        assertThat(consumedEventMapper.countByGroupAndEventId(group, event.eventId())).isEqualTo(1);
    }

    @Test
    void outboxRequiresTransactionAndRollsBackAtomically() {
        String noTxEventId = "evt-notx-" + UUID.randomUUID();
        assertThatThrownBy(() -> outboxService.saveInCurrentTransaction(
                OutboxCommand.orderExpiryRequested(noTxEventId, "ORD-NOTX", Instant.now(), Instant.now().plusSeconds(10))))
                .isInstanceOf(IllegalTransactionStateException.class);

        String rolledBackEventId = "evt-rb-" + UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            outboxService.saveInCurrentTransaction(
                    OutboxCommand.orderExpiryRequested(rolledBackEventId, "ORD-RB", Instant.now(), Instant.now().plusSeconds(10)));
            status.setRollbackOnly();
        });
        assertThat(outboxEventMapper.findByEventId(rolledBackEventId)).isNull();
    }

    @Test
    void delayedOrderExpiryMessageIsDeliveredAfterExpireAtAndConsumedOnce() throws Exception {
        String eventId = "evt-delay-" + UUID.randomUUID();
        String orderNo = "ORD-DELAY-" + UUID.randomUUID().toString().substring(0, 8);
        Instant occurredAt = Instant.now();
        Instant expireAt = occurredAt.plusSeconds(6);

        transactionTemplate.executeWithoutResult(status ->
                outboxService.saveInCurrentTransaction(
                        OutboxCommand.orderExpiryRequested(eventId, orderNo, occurredAt, expireAt)));

        OutboxEventEntity pending = outboxEventMapper.findByEventId(eventId);
        assertThat(pending).isNotNull();
        assertThat(pending.getStatus()).isEqualTo(OutboxStatus.PENDING.name());

        assertThat(outboxRelayService.relaySingle(pending, Instant.now())).isTrue();

        OutboxEventEntity sent = outboxEventMapper.findByEventId(eventId);
        assertThat(sent.getStatus()).isEqualTo(OutboxStatus.SENT.name());
        assertThat(sent.getSentAt()).isNotNull();

        waitUntilOrderClosed(orderNo, Duration.ofSeconds(35));

        assertThat(gateway.closeCount(orderNo)).isEqualTo(1);
        assertThat(gateway.closedAt(orderNo)).isAfterOrEqualTo(expireAt.minusSeconds(1));
        assertThat(consumedEventMapper.countByGroupAndEventId(
                messagingProperties.getOrderExpiryConsumerGroup(), eventId)).isEqualTo(1);
    }

    @Test
    void sendAckLossResendsWithSameEventIdAndConsumerDeduplicates() throws Exception {
        String eventId = "evt-ackloss-" + UUID.randomUUID();
        String orderNo = "ORD-ACKLOSS-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();

        transactionTemplate.executeWithoutResult(status ->
                outboxService.saveInCurrentTransaction(
                        OutboxCommand.orderExpiryRequested(eventId, orderNo, now, now)));

        AtomicBoolean loseAckOnce = new AtomicBoolean(true);
        OrderExpiryMessageSender ackLossSender = event -> {
            // Broker receives the real message first
            realSender.send(event);
            if (loseAckOnce.compareAndSet(true, false)) {
                // Simulate network timeout / lost ack before Outbox marks SENT
                throw new IOException("Simulated lost send acknowledgement");
            }
        };
        OutboxRelayService relayWithAckLoss = new OutboxRelayService(outboxEventMapper, ackLossSender, messagingProperties);

        OutboxEventEntity firstAttempt = outboxEventMapper.findByEventId(eventId);
        assertThat(relayWithAckLoss.relaySingle(firstAttempt, Instant.now())).isFalse();

        // Still PENDING with retryCount=1 and the EXACT same eventId
        OutboxEventEntity afterFailure = outboxEventMapper.findByEventId(eventId);
        assertThat(afterFailure.getStatus()).isEqualTo(OutboxStatus.PENDING.name());
        assertThat(afterFailure.getRetryCount()).isEqualTo(1);
        assertThat(afterFailure.getEventId()).isEqualTo(eventId);
        assertThat(afterFailure.getLastError()).contains("Simulated lost send acknowledgement");

        // Second attempt resends to real RocketMQ with the original eventId and marks SENT
        assertThat(relayWithAckLoss.relaySingle(afterFailure, Instant.now())).isTrue();
        OutboxEventEntity afterRetry = outboxEventMapper.findByEventId(eventId);
        assertThat(afterRetry.getStatus()).isEqualTo(OutboxStatus.SENT.name());

        // Drain both messages from real RocketMQ; consumer must execute closeExpiredOrder only ONCE
        waitUntilOrderClosed(orderNo, Duration.ofSeconds(25));
        // Poll extra rounds to ensure the duplicate message is also received and acked without re-closing
        Instant drainDeadline = Instant.now().plusSeconds(4);
        while (Instant.now().isBefore(drainDeadline)) {
            orderExpiryConsumer.pollOnce(16);
        }

        assertThat(gateway.closeCount(orderNo)).isEqualTo(1);
        assertThat(consumedEventMapper.countByGroupAndEventId(
                messagingProperties.getOrderExpiryConsumerGroup(), eventId)).isEqualTo(1);
    }

    @Test
    void brokerOutageRetriesAndRedeliversImmediatelyOnceRecovered() throws Exception {
        String eventId = "evt-outage-" + UUID.randomUUID();
        String orderNo = "ORD-OUTAGE-" + UUID.randomUUID().toString().substring(0, 8);
        Instant pastExpireAt = Instant.now().minusSeconds(5);

        transactionTemplate.executeWithoutResult(status ->
                outboxService.saveInCurrentTransaction(
                        OutboxCommand.orderExpiryRequested(eventId, orderNo, pastExpireAt.minusSeconds(10), pastExpireAt)));

        AtomicBoolean brokerDown = new AtomicBoolean(true);
        OrderExpiryMessageSender outageSender = event -> {
            if (brokerDown.get()) {
                throw new IOException("Simulated RocketMQ broker unavailable");
            }
            realSender.send(event);
        };
        OutboxRelayService outageRelay = new OutboxRelayService(outboxEventMapper, outageSender, messagingProperties);

        OutboxEventEntity pending = outboxEventMapper.findByEventId(eventId);
        assertThat(outageRelay.relaySingle(pending, Instant.now())).isFalse();

        OutboxEventEntity retrying = outboxEventMapper.findByEventId(eventId);
        assertThat(retrying.getStatus()).isEqualTo(OutboxStatus.PENDING.name());
        assertThat(retrying.getRetryCount()).isEqualTo(1);

        // Broker recovers; move next_retry_at to an earlier timestamp so this event is prioritized in the batch
        brokerDown.set(false);
        retrying.setNextRetryAt(LocalDateTime.ofInstant(Instant.now().minusSeconds(3600), ZoneOffset.UTC));
        outboxEventMapper.updateById(retrying);

        int sentCount = outageRelay.relayPendingBatch(Instant.now());
        assertThat(sentCount).isGreaterThanOrEqualTo(1);
        assertThat(outboxEventMapper.findByEventId(eventId).getStatus()).isEqualTo(OutboxStatus.SENT.name());

        // Already-expired message is delivered immediately on recovery
        waitUntilOrderClosed(orderNo, Duration.ofSeconds(25));
        assertThat(gateway.closeCount(orderNo)).isEqualTo(1);
    }

    @Test
    void expiryScannerPaginatesAndCallsSameCloseGateway() {
        Instant now = Instant.now();
        gateway.seedExpiredOrders(List.of(
                new ExpiredOrderSummary("ORD-SCAN-01", now.minusSeconds(30)),
                new ExpiredOrderSummary("ORD-SCAN-02", now.minusSeconds(30)),
                new ExpiredOrderSummary("ORD-SCAN-03", now.minusSeconds(20)),
                new ExpiredOrderSummary("ORD-SCAN-04", now.minusSeconds(10)),
                new ExpiredOrderSummary("ORD-SCAN-05", now.minusSeconds(5)),
                new ExpiredOrderSummary("ORD-SCAN-FUTURE", now.plusSeconds(60))));

        int processed = orderExpiryScanService.scanAndCloseExpiredOrders(now);
        assertThat(processed).isEqualTo(5);
        assertThat(gateway.closeCount("ORD-SCAN-01")).isEqualTo(1);
        assertThat(gateway.closeCount("ORD-SCAN-02")).isEqualTo(1);
        assertThat(gateway.closeCount("ORD-SCAN-03")).isEqualTo(1);
        assertThat(gateway.closeCount("ORD-SCAN-04")).isEqualTo(1);
        assertThat(gateway.closeCount("ORD-SCAN-05")).isEqualTo(1);
        assertThat(gateway.closeCount("ORD-SCAN-FUTURE")).isEqualTo(0);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MALL_BROKER_OUTAGE_TEST", matches = "true")
    void realRocketMqBrokerStopAndStartTriggersOutboxRetryAndRedelivery() throws Exception {
        String eventId = "evt-real-outage-" + UUID.randomUUID();
        String orderNo = "ORD-REAL-OUTAGE-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();

        transactionTemplate.executeWithoutResult(status ->
                outboxService.saveInCurrentTransaction(
                        OutboxCommand.orderExpiryRequested(eventId, orderNo, now, now.plusSeconds(2))));

        String broker = System.getenv().getOrDefault("MALL_TEST_BROKER_CONTAINER", "shangcheng-rocketmq-broker-1");
        runDocker("stop", broker);
        try {
            // Allow proxy route cache to observe broker unavailability and attempt relay
            OutboxEventEntity pending = outboxEventMapper.findByEventId(eventId);
            boolean sentWhileDown = outboxRelayService.relaySingle(pending, Instant.now());
            assertThat(sentWhileDown).isFalse();

            OutboxEventEntity failed = outboxEventMapper.findByEventId(eventId);
            assertThat(failed.getStatus()).isEqualTo(OutboxStatus.PENDING.name());
            assertThat(failed.getRetryCount()).isEqualTo(1);
            assertThat(failed.getEventId()).isEqualTo(eventId);
        } finally {
            runDocker("start", broker);
        }

        // Wait for broker to register back with namesrv/proxy, then retry with the same eventId
        Instant retryDeadline = Instant.now().plusSeconds(45);
        boolean recovered = false;
        while (Instant.now().isBefore(retryDeadline)) {
            OutboxEventEntity current = outboxEventMapper.findByEventId(eventId);
            if (outboxRelayService.relaySingle(current, Instant.now())) {
                recovered = true;
                break;
            }
            Thread.sleep(2000L);
        }
        assertThat(recovered).isTrue();
        assertThat(outboxEventMapper.findByEventId(eventId).getStatus()).isEqualTo(OutboxStatus.SENT.name());

        orderExpiryConsumer.resetConsumer();
        waitUntilOrderClosed(orderNo, Duration.ofSeconds(30));
        assertThat(gateway.closeCount(orderNo)).isEqualTo(1);
    }

    private static void runDocker(String... args) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add("docker");
        cmd.addAll(List.of(args));
        Process process = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        int exit = process.waitFor();
        if (exit != 0) {
            throw new IllegalStateException("docker " + String.join(" ", args) + " failed with exit " + exit);
        }
    }

    private void waitUntilOrderClosed(String orderNo, Duration timeout) throws Exception {
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            orderExpiryConsumer.pollOnce(16);
            if (gateway.closeCount(orderNo) > 0) {
                return;
            }
        }
        throw new AssertionError("Timed out waiting for order expiry consumption of " + orderNo);
    }
}
