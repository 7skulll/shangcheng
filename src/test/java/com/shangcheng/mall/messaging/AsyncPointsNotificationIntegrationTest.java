package com.shangcheng.mall.messaging;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.messaging.api.OrderCompletedEvent;
import com.shangcheng.mall.messaging.api.OrderPaidEvent;
import com.shangcheng.mall.messaging.api.OrderRefundedEvent;
import com.shangcheng.mall.messaging.api.TradeEventTypes;
import com.shangcheng.mall.messaging.config.MessagingProperties;
import com.shangcheng.mall.messaging.domain.DeadLetterStatus;
import com.shangcheng.mall.messaging.domain.MqDeadLetterEventEntity;
import com.shangcheng.mall.messaging.domain.OutboxEventEntity;
import com.shangcheng.mall.messaging.domain.OutboxMessageType;
import com.shangcheng.mall.messaging.domain.OutboxStatus;
import com.shangcheng.mall.messaging.mapper.MqConsumedEventMapper;
import com.shangcheng.mall.messaging.mapper.MqDeadLetterEventMapper;
import com.shangcheng.mall.messaging.mapper.OutboxEventMapper;
import com.shangcheng.mall.messaging.service.OutboxRelayService;
import com.shangcheng.mall.messaging.service.TradeEventConsumer;
import com.shangcheng.mall.messaging.service.TradeEventConsumerManager;
import com.shangcheng.mall.notification.channel.MockNotificationChannel;
import com.shangcheng.mall.notification.domain.NotificationLogEntity;
import com.shangcheng.mall.notification.domain.NotificationStatus;
import com.shangcheng.mall.notification.mapper.NotificationLogMapper;
import com.shangcheng.mall.notification.service.NotificationEventHandler;
import com.shangcheng.mall.notification.service.NotificationService;
import com.shangcheng.mall.order.port.OrderOutboxPort;
import com.shangcheng.mall.order.port.OrderPaidOutboxCommand;
import com.shangcheng.mall.points.service.PointsEventHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "MALL_DB_PASSWORD", matches = ".+")
class AsyncPointsNotificationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private InventoryApplicationService inventoryService;

    @Autowired
    private OutboxEventMapper outboxEventMapper;

    @Autowired
    private MqConsumedEventMapper consumedEventMapper;

    @Autowired
    private MqDeadLetterEventMapper deadLetterEventMapper;

    @Autowired
    private NotificationLogMapper notificationLogMapper;

    @Autowired
    private OutboxRelayService outboxRelayService;

    @Autowired
    private TradeEventConsumerManager consumerManager;

    @Autowired
    private MessagingProperties messagingProperties;

    @MockitoSpyBean
    private MockNotificationChannel mockNotificationChannel;

    @Autowired
    private OrderOutboxPort orderOutboxPort;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private PointsEventHandler pointsEventHandler;

    @Autowired
    private NotificationEventHandler notificationEventHandler;

    private double originalRateLimit;
    private int originalMaxRetries;

    @BeforeEach
    void setUp() {
        originalRateLimit = messagingProperties.getTradeConsumerRateLimitPerSecond();
        originalMaxRetries = messagingProperties.getTradeConsumerMaxRetries();
        messagingProperties.setTradeConsumerRateLimitPerSecond(100.0);
        messagingProperties.setTradeConsumerMaxRetries(3);
        mockNotificationChannel.reset();
        for (TradeEventConsumer consumer : consumerManager.getAllConsumers()) {
            consumer.resetRateLimiter();
            consumer.resetFailureCounters();
        }
    }

    @AfterEach
    void tearDown() {
        messagingProperties.setTradeConsumerRateLimitPerSecond(originalRateLimit);
        messagingProperties.setTradeConsumerMaxRetries(originalMaxRetries);
        mockNotificationChannel.reset();
        for (TradeEventConsumer consumer : consumerManager.getAllConsumers()) {
            consumer.resetRateLimiter();
            consumer.resetFailureCounters();
        }
    }

    @Test
    void outboxEventRollsBackWhenBusinessTransactionRollsBack() {
        String eventId = "order-paid-rollback-" + UUID.randomUUID().toString().substring(0, 8);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            orderOutboxPort.saveOrderPaid(new OrderPaidOutboxCommand(
                    eventId, "ORD-ROLLBACK-1", 9001L, 12300L, Instant.now(), Instant.now()));
            throw new IllegalStateException("Simulated business tx rollback");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(outboxEventMapper.findByEventId(eventId)).isNull();
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MALL_ROCKETMQ_PROBE", matches = "true")
    void endToEndPaidCompletedRefundedViaRealRocketMqWithIdempotencyAndAuth() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc011_adm_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc011_buy_" + suffix, "BUYER");
        TokenInfo otherBuyer = issueToken("sc011_oth_" + suffix, "BUYER");

        ProductSku sku = createPublishedProductSku(admin.token(), suffix, 12345L);
        inventoryService.initializeInventory(sku.skuId(), 5);
        long addressId = createBuyerAddress(buyer.token(), "Points Buyer", "13800138011");

        // 1. Checkout & Pay -> OrderPaid outbox event
        String orderNo = checkoutAndPay(buyer.token(), sku.skuId(), 1, addressId, "sc011-e2e-" + suffix);
        String paidEventId = "order-paid-" + orderNo;
        OutboxEventEntity paidOutbox = outboxEventMapper.findByEventId(paidEventId);
        assertThat(paidOutbox).isNotNull();
        assertThat(paidOutbox.getEventType()).isEqualTo(TradeEventTypes.ORDER_PAID);
        assertThat(paidOutbox.getTopic()).isEqualTo(messagingProperties.getTradeEventsTopic());
        assertThat(paidOutbox.getMessageType()).isEqualTo(OutboxMessageType.NORMAL.name());

        // 2. Ship & Confirm Receipt -> OrderCompleted outbox event
        shipOrder(admin.token(), orderNo, "SF", "SF" + suffix);
        confirmReceipt(buyer.token(), orderNo);
        String completedEventId = "order-completed-" + orderNo;
        OutboxEventEntity completedOutbox = outboxEventMapper.findByEventId(completedEventId);
        assertThat(completedOutbox).isNotNull();
        assertThat(completedOutbox.getEventType()).isEqualTo(TradeEventTypes.ORDER_COMPLETED);

        // 3. Relay to real RocketMQ and consume by both groups
        assertThat(outboxRelayService.relaySingle(paidOutbox, Instant.now())).isTrue();
        assertThat(outboxRelayService.relaySingle(completedOutbox, Instant.now())).isTrue();
        assertThat(outboxEventMapper.findByEventId(paidEventId).getStatus()).isEqualTo(OutboxStatus.SENT.name());
        assertThat(outboxEventMapper.findByEventId(completedEventId).getStatus()).isEqualTo(OutboxStatus.SENT.name());

        TradeEventConsumer pointsConsumer = consumerManager.getConsumer(messagingProperties.getPointsConsumerGroup());
        TradeEventConsumer notifConsumer = consumerManager.getConsumer(messagingProperties.getNotificationConsumerGroup());

        drainUntilConsumed(pointsConsumer, messagingProperties.getPointsConsumerGroup(), completedEventId);
        drainUntilConsumed(notifConsumer, messagingProperties.getNotificationConsumerGroup(), paidEventId);
        drainUntilConsumed(notifConsumer, messagingProperties.getNotificationConsumerGroup(), completedEventId);

        // Verify points earned = floor(12345 / 100) = 123
        mockMvc.perform(get("/api/v1/points/account")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(buyer.userId()))
                .andExpect(jsonPath("$.balance").value(123))
                .andExpect(jsonPath("$.totalEarned").value(123))
                .andExpect(jsonPath("$.totalDeducted").value(0));

        mockMvc.perform(get("/api/v1/points/ledger")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].eventId").value(completedEventId))
                .andExpect(jsonPath("$[0].pointsDelta").value(123));

        // Verify ownership check: otherBuyer cannot read buyer's points
        mockMvc.perform(get("/api/v1/points/users/{userId}/account", buyer.userId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherBuyer.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("POINTS_FORBIDDEN"));
        mockMvc.perform(get("/api/v1/points/users/{userId}/ledger", buyer.userId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherBuyer.token()))
                .andExpect(status().isForbidden());

        // Verify notifications logged and executed outside DB transaction
        NotificationLogEntity paidLog = notificationLogMapper.findByEventIdAndChannel(
                paidEventId, MockNotificationChannel.CHANNEL_NAME);
        NotificationLogEntity completedLog = notificationLogMapper.findByEventIdAndChannel(
                completedEventId, MockNotificationChannel.CHANNEL_NAME);
        assertThat(paidLog).isNotNull();
        assertThat(paidLog.getStatus()).isEqualTo(NotificationStatus.SUCCEEDED.name());
        assertThat(paidLog.getRequestNo()).isEqualTo(
                NotificationService.buildRequestNo(MockNotificationChannel.CHANNEL_NAME, paidEventId));
        assertThat(completedLog).isNotNull();
        assertThat(completedLog.getStatus()).isEqualTo(NotificationStatus.SUCCEEDED.name());
        assertThat(mockNotificationChannel.getAttempts())
                .isNotEmpty()
                .allSatisfy(attempt -> assertThat(attempt.transactionActive()).isFalse());

        // 4. Duplicate delivery / replay with same eventId must NOT double-credit or resend
        pointsEventHandler.handle(completedEventId, TradeEventTypes.ORDER_COMPLETED, orderNo, completedOutbox.getPayload());
        notificationEventHandler.handle(paidEventId, TradeEventTypes.ORDER_PAID, orderNo, paidOutbox.getPayload());
        assertThat(mockNotificationChannel.countSuccessfulSendsForRequestNo(paidLog.getRequestNo())).isEqualTo(1L);
        mockMvc.perform(get("/api/v1/points/account")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(123));

        // 5. Return & Refund -> OrderRefunded outbox event -> points clawed back to 0
        String aftersaleNo = requestAftersale(buyer.token(), orderNo, "RETURN_AND_REFUND");
        approveAftersale(admin.token(), aftersaleNo);
        registerReturnShipment(buyer.token(), aftersaleNo, "YT", "YT" + suffix);
        acceptReturn(admin.token(), aftersaleNo);
        executeMockRefund(admin.token(), aftersaleNo);

        String refundedEventId = "order-refunded-" + aftersaleNo;
        OutboxEventEntity refundedOutbox = outboxEventMapper.findByEventId(refundedEventId);
        assertThat(refundedOutbox).isNotNull();
        assertThat(refundedOutbox.getEventType()).isEqualTo(TradeEventTypes.ORDER_REFUNDED);

        assertThat(outboxRelayService.relaySingle(refundedOutbox, Instant.now())).isTrue();
        drainUntilConsumed(pointsConsumer, messagingProperties.getPointsConsumerGroup(), refundedEventId);
        drainUntilConsumed(notifConsumer, messagingProperties.getNotificationConsumerGroup(), refundedEventId);

        mockMvc.perform(get("/api/v1/points/account")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.totalEarned").value(123))
                .andExpect(jsonPath("$.totalDeducted").value(123));

        // Duplicate refund event must NOT deduct again or go negative
        pointsEventHandler.handle(refundedEventId, TradeEventTypes.ORDER_REFUNDED, orderNo, refundedOutbox.getPayload());
        mockMvc.perform(get("/api/v1/points/account")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.totalDeducted").value(123));

        // 6. Refund-only (order never completed) -> points clawback is 0, never negative
        String orderNo2 = checkoutAndPay(buyer.token(), sku.skuId(), 1, addressId, "sc011-refonly-" + suffix);
        String aftersaleNo2 = requestAftersale(buyer.token(), orderNo2, "REFUND_ONLY");
        approveAftersale(admin.token(), aftersaleNo2);
        executeMockRefund(admin.token(), aftersaleNo2);
        String refundedEventId2 = "order-refunded-" + aftersaleNo2;
        OutboxEventEntity refundedOutbox2 = outboxEventMapper.findByEventId(refundedEventId2);
        assertThat(outboxRelayService.relaySingle(refundedOutbox2, Instant.now())).isTrue();
        drainUntilConsumed(pointsConsumer, messagingProperties.getPointsConsumerGroup(), refundedEventId2);

        mockMvc.perform(get("/api/v1/points/account")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.totalDeducted").value(123));
    }

    @Test
    void notificationTransientFailureRetriesAndDeadLetterAdminReplayRecovers() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc011_dlq_adm_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc011_dlq_buy_" + suffix, "BUYER");

        // Part A: transient failure -> retry succeeds with same requestNo -> duplicate does not resend
        String retryEventId = "order-paid-retry-" + suffix;
        OrderPaidEvent retryEvent = new OrderPaidEvent(
                retryEventId, "ORD-RETRY-" + suffix, buyer.userId(), 5000L, Instant.now(), Instant.now());
        String retryPayload = objectMapper.writeValueAsString(retryEvent);
        mockNotificationChannel.failNextAttemptsForEvent(retryEventId, 1);

        TradeEventConsumer notifConsumer = consumerManager.getConsumer(messagingProperties.getNotificationConsumerGroup());
        boolean ack1 = notifConsumer.processEvent(retryEventId, TradeEventTypes.ORDER_PAID, retryEvent.orderNo(), retryPayload, 1);
        assertThat(ack1).isFalse();

        NotificationLogEntity failedLog = notificationLogMapper.findByEventIdAndChannel(
                retryEventId, MockNotificationChannel.CHANNEL_NAME);
        assertThat(failedLog).isNotNull();
        assertThat(failedLog.getStatus()).isEqualTo(NotificationStatus.FAILED.name());
        assertThat(failedLog.getAttemptCount()).isEqualTo(1);
        String requestNo = failedLog.getRequestNo();

        boolean ack2 = notifConsumer.processEvent(retryEventId, TradeEventTypes.ORDER_PAID, retryEvent.orderNo(), retryPayload, 2);
        assertThat(ack2).isTrue();
        NotificationLogEntity succeededLog = notificationLogMapper.findByRequestNo(requestNo);
        assertThat(succeededLog.getStatus()).isEqualTo(NotificationStatus.SUCCEEDED.name());
        assertThat(succeededLog.getAttemptCount()).isEqualTo(2);

        // Duplicate after success must not call channel again
        notifConsumer.processEvent(retryEventId, TradeEventTypes.ORDER_PAID, retryEvent.orderNo(), retryPayload, 3);
        assertThat(mockNotificationChannel.countSuccessfulSendsForRequestNo(requestNo)).isEqualTo(1L);

        // Part B: persistent failure -> enters mq_dead_letter_event -> admin queries & replays
        String dlqEventId = "order-paid-dlq-" + suffix;
        OrderPaidEvent dlqEvent = new OrderPaidEvent(
                dlqEventId, "ORD-DLQ-" + suffix, buyer.userId(), 8800L, Instant.now(), Instant.now());
        String dlqPayload = objectMapper.writeValueAsString(dlqEvent);
        mockNotificationChannel.failAlwaysForEvent(dlqEventId, "Channel 503 unavailable");

        assertThat(notifConsumer.processEvent(dlqEventId, TradeEventTypes.ORDER_PAID, dlqEvent.orderNo(), dlqPayload, 1)).isFalse();
        assertThat(notifConsumer.processEvent(dlqEventId, TradeEventTypes.ORDER_PAID, dlqEvent.orderNo(), dlqPayload, 2)).isFalse();
        assertThat(notifConsumer.processEvent(dlqEventId, TradeEventTypes.ORDER_PAID, dlqEvent.orderNo(), dlqPayload, 3)).isTrue();

        MqDeadLetterEventEntity dlq = deadLetterEventMapper.findByGroupAndEventId(
                messagingProperties.getNotificationConsumerGroup(), dlqEventId);
        assertThat(dlq).isNotNull();
        assertThat(dlq.getStatus()).isEqualTo(DeadLetterStatus.OPEN.name());
        assertThat(dlq.getFailureCount()).isGreaterThanOrEqualTo(3);

        // Buyer cannot access admin DLQ endpoints
        mockMvc.perform(get("/api/v1/admin/dead-letters")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/dead-letters/{id}/replay", dlq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isForbidden());

        // Admin lists OPEN dead letters
        mockMvc.perform(get("/api/v1/admin/dead-letters")
                        .param("status", "OPEN")
                        .param("consumerGroup", messagingProperties.getNotificationConsumerGroup())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.eventId == '" + dlqEventId + "')]").exists());

        // Clear fault and replay via Admin API using original eventId
        mockNotificationChannel.clearFaultsForEvent(dlqEventId);
        mockMvc.perform(post("/api/v1/admin/dead-letters/{id}/replay", dlq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.eventId").value(dlqEventId))
                .andExpect(jsonPath("$.status").value("REPLAYED"))
                .andExpect(jsonPath("$.replayCount").value(1));

        NotificationLogEntity recoveredLog = notificationLogMapper.findByEventIdAndChannel(
                dlqEventId, MockNotificationChannel.CHANNEL_NAME);
        assertThat(recoveredLog).isNotNull();
        assertThat(recoveredLog.getStatus()).isEqualTo(NotificationStatus.SUCCEEDED.name());
        assertThat(mockNotificationChannel.countSuccessfulSendsForRequestNo(recoveredLog.getRequestNo())).isEqualTo(1L);

        // Replaying again via batch endpoint stays idempotent (still only 1 successful send)
        mockMvc.perform(post("/api/v1/admin/dead-letters/replay-batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[" + dlq.getId() + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.succeeded").value(1));
        assertThat(mockNotificationChannel.countSuccessfulSendsForRequestNo(recoveredLog.getRequestNo())).isEqualTo(1L);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MALL_ROCKETMQ_PROBE", matches = "true")
    void rocketMqRedeliveryReachesDeadLetterAndAdminReplayRecovers() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc011_mq_dlq_" + suffix, "ADMIN");
        String group = messagingProperties.getNotificationConsumerGroup();
        TradeEventConsumer consumer = consumerManager.getConsumer(group);
        String eventId = "order-paid-broker-dlq-" + suffix;
        String orderNo = "ORD-BROKER-DLQ-" + suffix;
        mockNotificationChannel.failAlwaysForEvent(eventId, "Injected broker redelivery test fault");

        Instant now = Instant.now();
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                orderOutboxPort.saveOrderPaid(new OrderPaidOutboxCommand(
                        eventId, orderNo, admin.userId(), 1000L, now, now)));
        assertThat(outboxRelayService.relaySingle(outboxEventMapper.findByEventId(eventId), now)).isTrue();

        Instant deadline = Instant.now().plusSeconds(60);
        MqDeadLetterEventEntity dlq = null;
        while (dlq == null && Instant.now().isBefore(deadline)) {
            consumer.pollOnce(16);
            dlq = deadLetterEventMapper.findByGroupAndEventId(group, eventId);
        }
        assertThat(dlq).isNotNull();
        assertThat(dlq.getFailureCount()).isEqualTo(3);
        assertThat(dlq.getStatus()).isEqualTo(DeadLetterStatus.OPEN.name());
        String requestNo = NotificationService.buildRequestNo(MockNotificationChannel.CHANNEL_NAME, eventId);
        NotificationLogEntity failed = notificationLogMapper.findByRequestNo(requestNo);
        assertThat(failed.getAttemptCount()).isEqualTo(3);
        assertThat(failed.getStatus()).isEqualTo(NotificationStatus.FAILED.name());

        mockNotificationChannel.clearFaultsForEvent(eventId);
        mockMvc.perform(post("/api/v1/admin/dead-letters/{id}/replay", dlq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value(eventId))
                .andExpect(jsonPath("$.status").value("REPLAYED"));
        assertThat(mockNotificationChannel.countSuccessfulSendsForRequestNo(requestNo)).isEqualTo(1);
        assertThat(consumedEventMapper.countByGroupAndEventId(group, eventId)).isEqualTo(1);
    }

    @Test
    void concurrentAdminReplaysSendOneNotificationForTheSameRequest() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc011_race_" + suffix, "ADMIN");
        String group = messagingProperties.getNotificationConsumerGroup();
        String eventId = "order-paid-replay-race-" + suffix;
        String orderNo = "ORD-REPLAY-RACE-" + suffix;
        String payload = objectMapper.writeValueAsString(new OrderPaidEvent(
                eventId, orderNo, admin.userId(), 1000L, Instant.now(), Instant.now()));
        String requestNo = NotificationService.buildRequestNo(MockNotificationChannel.CHANNEL_NAME, eventId);

        mockNotificationChannel.failAlwaysForEvent(eventId, "Injected failure before replay");
        TradeEventConsumer consumer = consumerManager.getConsumer(group);
        assertThat(consumer.processEvent(eventId, TradeEventTypes.ORDER_PAID, orderNo, payload, 3)).isTrue();
        mockNotificationChannel.clearFaultsForEvent(eventId);
        long deadLetterId = deadLetterEventMapper.findByGroupAndEventId(group, eventId).getId();

        CountDownLatch firstSendEntered = new CountDownLatch(1);
        CountDownLatch bothSendsEntered = new CountDownLatch(2);
        CountDownLatch releaseChannel = new CountDownLatch(1);
        doAnswer(invocation -> {
            firstSendEntered.countDown();
            bothSendsEntered.countDown();
            if (!releaseChannel.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting to release the test notification channel");
            }
            return invocation.callRealMethod();
        }).when(mockNotificationChannel).send(argThat(request -> requestNo.equals(request.requestNo())));

        try (var workers = Executors.newFixedThreadPool(2)) {
            try {
                var first = workers.submit(() -> mockMvc.perform(
                        post("/api/v1/admin/dead-letters/{id}/replay", deadLetterId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                        .andExpect(status().isOk()).andReturn());
                assertThat(firstSendEntered.await(5, TimeUnit.SECONDS)).isTrue();
                var second = workers.submit(() -> mockMvc.perform(
                        post("/api/v1/admin/dead-letters/{id}/replay", deadLetterId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                        .andExpect(status().isOk()).andReturn());
                bothSendsEntered.await(3, TimeUnit.SECONDS);
                releaseChannel.countDown();
                first.get(10, TimeUnit.SECONDS);
                second.get(10, TimeUnit.SECONDS);
            } finally {
                releaseChannel.countDown();
            }
        }
        assertThat(consumedEventMapper.countByGroupAndEventId(group, eventId)).isEqualTo(1);
        assertThat(mockNotificationChannel.countSuccessfulSendsForRequestNo(requestNo)).isEqualTo(1);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MALL_ROCKETMQ_PROBE", matches = "true")
    void consumerRateLimitThrottlesMessageProcessing() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo buyer = issueToken("sc011_rl_buy_" + suffix, "BUYER");
        TradeEventConsumer pointsConsumer = consumerManager.getConsumer(messagingProperties.getPointsConsumerGroup());
        pointsConsumer.resetRateLimiter();

        // Publish 4 OrderCompleted events to real RocketMQ
        int messageCount = 4;
        String lastEventId = null;
        for (int i = 0; i < messageCount; i++) {
            String orderNo = "ORD-RL-" + suffix + "-" + i;
            String eventId = "order-completed-" + orderNo;
            lastEventId = eventId;
            OrderCompletedEvent event = new OrderCompletedEvent(
                    eventId, orderNo, buyer.userId(), 1000L, Instant.now(), Instant.now());
            String payload = objectMapper.writeValueAsString(event);
            TransactionTemplate tx = new TransactionTemplate(transactionManager);
            tx.executeWithoutResult(status -> orderOutboxPort.saveOrderCompleted(
                    new com.shangcheng.mall.order.port.OrderCompletedOutboxCommand(
                            eventId, orderNo, buyer.userId(), 1000L, event.completedAt(), event.occurredAt())));
            OutboxEventEntity entity = outboxEventMapper.findByEventId(eventId);
            assertThat(outboxRelayService.relaySingle(entity, Instant.now())).isTrue();
            assertThat(payload).isNotBlank();
        }

        // Set rate limit to 4 msg/sec -> 4 messages require at least 3 intervals = ~750ms
        messagingProperties.setTradeConsumerRateLimitPerSecond(4.0);
        pointsConsumer.resetRateLimiter();

        long startNanos = System.nanoTime();
        drainUntilConsumed(pointsConsumer, messagingProperties.getPointsConsumerGroup(), lastEventId);
        long elapsedMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();

        assertThat(elapsedMs).isGreaterThanOrEqualTo(650L);
        mockMvc.perform(get("/api/v1/points/account")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(40));
    }

    private void drainUntilConsumed(TradeEventConsumer consumer, String group, String eventId) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000L;
        while (System.currentTimeMillis() < deadline) {
            if (consumedEventMapper.countByGroupAndEventId(group, eventId) > 0) {
                return;
            }
            consumer.pollOnce(16);
        }
        assertThat(consumedEventMapper.countByGroupAndEventId(group, eventId))
                .as("Expected eventId=%s to be consumed by group=%s", eventId, group)
                .isGreaterThan(0);
    }

    private TokenInfo issueToken(String username, String role) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/dev/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","role":"%s"}
                                """.formatted(username, role)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        return new TokenInfo(node.get("user").get("userId").asLong(), node.get("token").asText());
    }

    private ProductSku createPublishedProductSku(String adminToken, String suffix, long priceFen) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "SC011 Product %s",
                                  "description": "Async points & notification test product",
                                  "skus": [
                                    {
                                      "skuCode": "SKU-SC011-%s",
                                      "skuName": "Standard",
                                      "priceFen": %d
                                    }
                                  ]
                                }
                                """.formatted(suffix, suffix, priceFen)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        long productId = node.get("productId").asLong();
        long skuId = node.get("skus").get(0).get("skuId").asLong();
        mockMvc.perform(post("/api/v1/admin/products/{id}/publish", productId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        return new ProductSku(productId, skuId);
    }

    private long createBuyerAddress(String buyerToken, String receiverName, String phone) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/addresses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "receiverName": "%s",
                                  "receiverPhone": "%s",
                                  "province": "Shanghai",
                                  "city": "Shanghai",
                                  "district": "Pudong",
                                  "detail": "No. 11 Async Road",
                                  "isDefault": true
                                }
                                """.formatted(receiverName, phone)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("addressId").asLong();
    }

    private String checkoutAndPay(String buyerToken, long skuId, int qty, long addressId, String idemKey) throws Exception {
        MvcResult cartResult = mockMvc.perform(post("/api/v1/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"skuId":%d,"quantity":%d,"selected":true}
                                """.formatted(skuId, qty)))
                .andExpect(status().isCreated())
                .andReturn();
        long cartVersion = objectMapper.readTree(cartResult.getResponse().getContentAsString()).get("version").asLong();

        MvcResult orderResult = mockMvc.perform(post("/api/v1/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "items":[{"skuId":%d,"quantity":%d,"cartVersion":%d}],
                                  "addressId":%d
                                }
                                """.formatted(skuId, qty, cartVersion, addressId)))
                .andExpect(status().isOk())
                .andReturn();
        String orderNo = objectMapper.readTree(orderResult.getResponse().getContentAsString()).get("orderNo").asText();

        mockMvc.perform(post("/api/v1/dev/orders/{orderNo}/mock-pay", orderNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isOk());
        return orderNo;
    }

    private void shipOrder(String adminToken, String orderNo, String carrier, String trackingNo) throws Exception {
        mockMvc.perform(post("/api/v1/admin/orders/{orderNo}/ship", orderNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"%s","trackingNo":"%s"}
                                """.formatted(carrier, trackingNo)))
                .andExpect(status().isOk());
    }

    private void confirmReceipt(String buyerToken, String orderNo) throws Exception {
        mockMvc.perform(post("/api/v1/orders/{orderNo}/confirm-receipt", orderNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isOk());
    }

    private String requestAftersale(String buyerToken, String orderNo, String type) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/aftersales")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderNo":"%s","type":"%s","reason":"SC-011 test refund"}
                                """.formatted(orderNo, type)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("aftersaleNo").asText();
    }

    private void approveAftersale(String adminToken, String aftersaleNo) throws Exception {
        mockMvc.perform(post("/api/v1/admin/aftersales/{aftersaleNo}/approve", aftersaleNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    private void registerReturnShipment(String buyerToken, String aftersaleNo, String carrier, String trackingNo) throws Exception {
        mockMvc.perform(post("/api/v1/aftersales/{aftersaleNo}/return-shipment", aftersaleNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"%s","trackingNo":"%s"}
                                """.formatted(carrier, trackingNo)))
                .andExpect(status().isOk());
    }

    private void acceptReturn(String adminToken, String aftersaleNo) throws Exception {
        mockMvc.perform(post("/api/v1/admin/aftersales/{aftersaleNo}/return-acceptance", aftersaleNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    private void executeMockRefund(String adminToken, String aftersaleNo) throws Exception {
        mockMvc.perform(post("/api/v1/dev/aftersales/{aftersaleNo}/mock-refund", aftersaleNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    private record TokenInfo(long userId, String token) {
    }

    private record ProductSku(long productId, long skuId) {
    }
}
