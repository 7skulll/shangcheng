package com.shangcheng.mall.integration;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.cart.service.RedisCartService;
import com.shangcheng.mall.governance.config.GovernanceProperties;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.messaging.config.MessagingProperties;
import com.shangcheng.mall.messaging.domain.OutboxEventEntity;
import com.shangcheng.mall.messaging.mapper.MqConsumedEventMapper;
import com.shangcheng.mall.messaging.mapper.OutboxEventMapper;
import com.shangcheng.mall.messaging.service.OutboxRelayService;
import com.shangcheng.mall.messaging.service.TradeEventConsumer;
import com.shangcheng.mall.messaging.service.TradeEventConsumerManager;
import com.shangcheng.mall.notification.channel.MockNotificationChannel;
import com.shangcheng.mall.notification.domain.NotificationLogEntity;
import com.shangcheng.mall.notification.domain.NotificationStatus;
import com.shangcheng.mall.notification.mapper.NotificationLogMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SC-013 integrated end-to-end verification combining SC-012 (Redis Lua rate limit + Redisson lock)
 * and SC-011 (Outbox -> real RocketMQ -> points credit/clawback + notification log).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "MALL_DB_PASSWORD", matches = ".+")
@EnabledIfEnvironmentVariable(named = "MALL_ROCKETMQ_PROBE", matches = "true")
class AsyncGovernanceEndToEndIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private InventoryApplicationService inventoryService;

    @Autowired
    private RedisCartService redisCartService;

    @Autowired
    private GovernanceProperties governanceProperties;

    @Autowired
    private MessagingProperties messagingProperties;

    @Autowired
    private OutboxEventMapper outboxEventMapper;

    @Autowired
    private MqConsumedEventMapper consumedEventMapper;

    @Autowired
    private OutboxRelayService outboxRelayService;

    @Autowired
    private TradeEventConsumerManager consumerManager;

    @Autowired
    private NotificationLogMapper notificationLogMapper;

    @Autowired
    private MockNotificationChannel mockNotificationChannel;

    private String originalRateLimitPrefix;
    private Duration originalOrderWindow;
    private int originalOrderUserLimit;
    private boolean originalOrderLockEnabled;

    @BeforeEach
    void setUp() {
        var rl = governanceProperties.getRateLimit();
        originalRateLimitPrefix = rl.getKeyPrefix();
        originalOrderWindow = rl.getOrderCreate().getWindow();
        originalOrderUserLimit = rl.getOrderCreate().getUserLimit();
        originalOrderLockEnabled = governanceProperties.getLock().isOrderCreateEnabled();

        rl.setKeyPrefix("mall:test:sc013:" + UUID.randomUUID().toString().substring(0, 8) + ":");
        rl.getOrderCreate().setWindow(Duration.ofSeconds(10));
        rl.getOrderCreate().setUserLimit(1);
        governanceProperties.getLock().setOrderCreateEnabled(true);
        mockNotificationChannel.reset();
    }

    @AfterEach
    void tearDown() {
        var rl = governanceProperties.getRateLimit();
        rl.setKeyPrefix(originalRateLimitPrefix);
        rl.getOrderCreate().setWindow(originalOrderWindow);
        rl.getOrderCreate().setUserLimit(originalOrderUserLimit);
        governanceProperties.getLock().setOrderCreateEnabled(originalOrderLockEnabled);
        mockNotificationChannel.reset();
    }

    @ParameterizedTest(name = "refund delivered before completion: {0}")
    @ValueSource(booleans = {false, true})
    void integratedRateLimitRedissonLockOutboxPointsAndNotificationFlow(boolean refundFirst) throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc013_adm_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc013_buy_" + suffix, "BUYER");

        long skuId = createPublishedSku(admin.token(), suffix, 25000L);
        inventoryService.initializeInventory(skuId, 5);
        long addressId = createBuyerAddress(buyer.token(), "SC013 Buyer", "13800138013");

        try {
            // 1. First order passes rate-limit (userLimit=1) & Redisson SKU lock
            var cartItem = redisCartService.addItem(buyer.userId(), skuId, 1);
            MvcResult orderRes = mockMvc.perform(post("/api/v1/orders")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                            .header("Idempotency-Key", "sc013-ord-1-" + suffix)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"items":[{"skuId":%d,"quantity":1,"cartVersion":%d}],"addressId":%d}
                                    """.formatted(skuId, cartItem.version(), addressId)))
                    .andExpect(status().isOk())
                    .andReturn();
            String orderNo = objectMapper.readTree(orderRes.getResponse().getContentAsString()).get("orderNo").asText();

            // 2. Immediate second order by same buyer is blocked by Redis Lua sliding-window rate limiter (429)
            mockMvc.perform(post("/api/v1/orders")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                            .header("Idempotency-Key", "sc013-ord-2-" + suffix)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"items":[{"skuId":%d,"quantity":1,"cartVersion":%d}],"addressId":%d}
                                    """.formatted(skuId, cartItem.version(), addressId)))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                    .andExpect(jsonPath("$.code").value("RATE_LIMITED"));

            // 3. Pay -> Ship -> Confirm Receipt
            mockMvc.perform(post("/api/v1/dev/orders/{orderNo}/mock-pay", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/admin/orders/{orderNo}/ship", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"carrier\":\"SF\",\"trackingNo\":\"SF13" + suffix + "\"}"))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/orders/{orderNo}/confirm-receipt", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk());

            String paidEventId = "order-paid-" + orderNo;
            String completedEventId = "order-completed-" + orderNo;
            OutboxEventEntity paidOutbox = outboxEventMapper.findByEventId(paidEventId);
            OutboxEventEntity completedOutbox = outboxEventMapper.findByEventId(completedEventId);
            assertThat(outboxRelayService.relaySingle(paidOutbox, Instant.now())).isTrue();
            String pointsGroup = messagingProperties.getPointsConsumerGroup();
            String notificationGroup = messagingProperties.getNotificationConsumerGroup();
            TradeEventConsumer pointsConsumer = consumerManager.getConsumer(pointsGroup);
            TradeEventConsumer notifConsumer = consumerManager.getConsumer(notificationGroup);
            drainUntilConsumed(notifConsumer, notificationGroup, paidEventId);

            if (!refundFirst) {
                assertThat(outboxRelayService.relaySingle(completedOutbox, Instant.now())).isTrue();
                drainUntilConsumed(pointsConsumer, pointsGroup, completedEventId);
                drainUntilConsumed(notifConsumer, notificationGroup, completedEventId);
                mockMvc.perform(get("/api/v1/points/account")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.balance").value(250));
            }
            NotificationLogEntity paidLog = notificationLogMapper.findByEventIdAndChannel(
                    paidEventId, MockNotificationChannel.CHANNEL_NAME);
            assertThat(paidLog.getStatus()).isEqualTo(NotificationStatus.SUCCEEDED.name());

            // 5. Return & Refund -> OrderRefunded -> points clawed back to 0
            String aftersaleNo = objectMapper.readTree(mockMvc.perform(post("/api/v1/aftersales")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"orderNo":"%s","type":"RETURN_AND_REFUND","reason":"SC-013 E2E"}
                                            """.formatted(orderNo)))
                            .andExpect(status().isCreated())
                            .andReturn().getResponse().getContentAsString())
                    .get("aftersaleNo").asText();
            mockMvc.perform(post("/api/v1/admin/aftersales/{as}/approve", aftersaleNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/aftersales/{as}/return-shipment", aftersaleNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"carrier\":\"YT\",\"trackingNo\":\"YT13" + suffix + "\"}"))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/admin/aftersales/{as}/return-acceptance", aftersaleNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/dev/aftersales/{as}/mock-refund", aftersaleNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                    .andExpect(status().isOk());

            String refundedEventId = "order-refunded-" + aftersaleNo;
            OutboxEventEntity refundedOutbox = outboxEventMapper.findByEventId(refundedEventId);
            assertThat(outboxRelayService.relaySingle(refundedOutbox, Instant.now())).isTrue();
            drainUntilConsumed(pointsConsumer, pointsGroup, refundedEventId);
            drainUntilConsumed(notifConsumer, notificationGroup, refundedEventId);

            if (refundFirst) {
                assertThat(consumedEventMapper.countByGroupAndEventId(pointsGroup, completedEventId)).isZero();
                assertThat(outboxRelayService.relaySingle(completedOutbox, Instant.now())).isTrue();
                drainUntilConsumed(pointsConsumer, pointsGroup, completedEventId);
                drainUntilConsumed(notifConsumer, notificationGroup, completedEventId);
            }

            long expectedEarnedAndDeducted = refundFirst ? 0 : 250;
            mockMvc.perform(get("/api/v1/points/account")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance").value(0))
                    .andExpect(jsonPath("$.totalEarned").value(expectedEarnedAndDeducted))
                    .andExpect(jsonPath("$.totalDeducted").value(expectedEarnedAndDeducted));
            assertThat(notificationLogMapper.findByEventIdAndChannel(
                    refundedEventId, MockNotificationChannel.CHANNEL_NAME).getStatus())
                    .isEqualTo(NotificationStatus.SUCCEEDED.name());
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    private void drainUntilConsumed(TradeEventConsumer consumer, String group, String eventId) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000L;
        while (System.currentTimeMillis() < deadline) {
            if (consumedEventMapper.countByGroupAndEventId(group, eventId) > 0) {
                return;
            }
            consumer.pollOnce(16);
        }
        assertThat(consumedEventMapper.countByGroupAndEventId(group, eventId)).isGreaterThan(0);
    }

    private TokenInfo issueToken(String username, String role) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/dev/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","role":"%s"}
                                """.formatted(username, role)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        return new TokenInfo(json.get("user").get("userId").asLong(), json.get("token").asText());
    }

    private long createPublishedSku(String adminToken, String suffix, long priceFen) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "SC013 Product %s",
                                  "description": "Integrated governance product",
                                  "skus": [{"skuCode": "SC013-%s", "skuName": "Default", "priceFen": %d}]
                                }
                                """.formatted(suffix, suffix, priceFen)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        long productId = json.get("productId").asLong();
        long skuId = json.get("skus").get(0).get("skuId").asLong();
        mockMvc.perform(post("/api/v1/admin/products/{id}/publish", productId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        return skuId;
    }

    private long createBuyerAddress(String buyerToken, String receiverName, String phone) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/addresses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "receiverName": "%s",
                                  "receiverPhone": "%s",
                                  "province": "Shanghai",
                                  "city": "Shanghai",
                                  "district": "Pudong",
                                  "detail": "No. 13 Integration Ave",
                                  "isDefault": true
                                }
                                """.formatted(receiverName, phone)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("addressId").asLong();
    }

    private record TokenInfo(long userId, String token) {
    }
}
