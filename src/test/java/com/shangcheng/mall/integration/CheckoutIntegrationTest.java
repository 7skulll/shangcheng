package com.shangcheng.mall.integration;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.messaging.api.OrderExpiryEvent;
import com.shangcheng.mall.messaging.config.MessagingProperties;
import com.shangcheng.mall.messaging.mapper.OutboxEventMapper;
import com.shangcheng.mall.messaging.service.OrderExpiryEventProcessor;
import com.shangcheng.mall.messaging.service.OrderExpiryScanService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "mall.trade.order-timeout=PT5S",
        "mall.messaging.relay-enabled=true",
        "mall.messaging.relay-fixed-delay=PT0.2S",
        "mall.messaging.consumer-enabled=true",
        "mall.messaging.scan-batch-size=2",
        "mall.messaging.scan-fixed-delay=PT0.2S"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@DirtiesContext
@EnabledIfEnvironmentVariable(named = "MALL_ROCKETMQ_PROBE", matches = "true")
class CheckoutIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private InventoryApplicationService inventory;
    @Autowired private MessagingProperties messaging;
    @Autowired private OutboxEventMapper outbox;
    @Autowired private OrderExpiryEventProcessor processor;
    @Autowired private OrderExpiryScanService scanner;

    @Test
    void checkoutPaysOrClosesThroughRealMessagingAndScheduledFallback() throws Exception {
        String runId = UUID.randomUUID().toString();
        String admin = token("admin-" + runId, "ADMIN");
        String buyer = token("buyer-" + runId, "BUYER");
        String otherBuyer = token("other-" + runId, "BUYER");

        JsonNode product = postJson("/api/v1/admin/products", admin, """
                {"name":"Checkout smoke","skus":[{"skuCode":"%s","skuName":"Standard","priceFen":1490}]}
                """.formatted(runId), 201);
        long sku = product.path("skus").get(0).path("skuId").asLong();
        postJson("/api/v1/admin/products/" + product.path("productId").asLong() + "/publish", admin, null, 200);
        String stockPath = "/api/v1/dev/inventory/" + sku + "/init";
        postJson(stockPath, null, "{\"availableQty\":3}", 401);
        postJson(stockPath, buyer, "{\"availableQty\":3}", 403);
        postJson(stockPath, admin, "{\"availableQty\":3}", 200);

        long paidCoupon = claimCoupon(admin, buyer, "pay-" + runId);
        String paid = checkout(buyer, sku, "pay-" + runId, paidCoupon);
        assertThat(couponStatus(paidCoupon)).isEqualTo("LOCKED");
        mvc.perform(get("/api/v1/orders/" + paid).header(HttpHeaders.AUTHORIZATION, "Bearer " + otherBuyer))
                .andExpect(status().isForbidden());
        String payPath = "/api/v1/dev/orders/" + paid + "/mock-pay";
        JsonNode payment = postJson(payPath, buyer, null, 200);
        assertThat(postJson(payPath, buyer, null, 200).path("paymentNo").asText())
                .isEqualTo(payment.path("paymentNo").asText());
        assertThat(inventory.getInventory(sku).orElseThrow().availableQty()).isEqualTo(2);
        assertThat(couponStatus(paidCoupon)).isEqualTo("USED");

        long mqCoupon = claimCoupon(admin, buyer, "mq-" + runId);
        String expired = checkout(buyer, sku, "mq-" + runId, mqCoupon);
        assertThat(couponStatus(mqCoupon)).isEqualTo("LOCKED");
        assertThat(orderStatus(expired)).isEqualTo("PENDING_PAYMENT");
        assertThat(inventory.getInventory(sku).orElseThrow().reservedQty()).isEqualTo(1);
        await(() -> "CLOSED".equals(orderStatus(expired)) && consumed(expired) == 1);
        assertThat(couponStatus(mqCoupon)).isEqualTo("AVAILABLE");
        assertThat(inventory.getInventory(sku).orElseThrow().availableQty()).isEqualTo(2);

        // Reprocess the exact persisted event through the transaction used by the MQ consumer.
        String eventId = jdbc.queryForObject(
                "SELECT event_id FROM outbox_event WHERE aggregate_id = ?", String.class, expired);
        OrderExpiryEvent event = json.readValue(outbox.findByEventId(eventId).getPayload(), OrderExpiryEvent.class);
        assertThat(processor.handleEvent(messaging.getOrderExpiryConsumerGroup(), event).status())
                .isEqualTo(OrderExpiryEventProcessor.ConsumptionStatus.DUPLICATE_IGNORED);
        String fallback;
        messaging.setRelayEnabled(false);
        messaging.setScanEnabled(true);
        try {
            long scanCoupon = claimCoupon(admin, buyer, "scan-" + runId);
            fallback = checkout(buyer, sku, "scan-" + runId, scanCoupon);
            assertThat(couponStatus(scanCoupon)).isEqualTo("LOCKED");
            await(() -> "CLOSED".equals(orderStatus(fallback)));
            assertThat(couponStatus(scanCoupon)).isEqualTo("AVAILABLE");
            assertThat(consumed(fallback)).isZero();
            assertThat(jdbc.queryForObject("SELECT status FROM outbox_event WHERE aggregate_id = ?",
                    String.class, fallback)).isEqualTo("PENDING");
        } finally {
            messaging.setScanEnabled(false);
        }
        assertThat(releaseCount(expired)).isEqualTo(1);
        assertThat(releaseCount(fallback)).isEqualTo(1);
        assertThat(consumed(expired)).isEqualTo(1);
        assertThat(orderStatus(paid)).isEqualTo("PAID");
        assertThat(inventory.getInventory(sku).orElseThrow().availableQty()).isEqualTo(2);
        assertThat(inventory.getInventory(sku).orElseThrow().reservedQty()).isZero();
    }

    @Test
    void expiryScanContinuesAcrossPagesWhenOneOrderFailsAndRetriesItNextRun() throws Exception {
        boolean relayEnabled = messaging.isRelayEnabled();
        boolean scanEnabled = messaging.isScanEnabled();
        messaging.setRelayEnabled(false);
        messaging.setScanEnabled(false);
        try {
            String runId = UUID.randomUUID().toString();
            String admin = token("scan-admin-" + runId, "ADMIN");
            String buyer = token("scan-buyer-" + runId, "BUYER");
            JsonNode product = postJson("/api/v1/admin/products", admin, """
                    {"name":"Expiry scan","skus":[{"skuCode":"%s","skuName":"Standard","priceFen":1490}]}
                    """.formatted(runId), 201);
            long sku = product.path("skus").get(0).path("skuId").asLong();
            postJson("/api/v1/admin/products/" + product.path("productId").asLong() + "/publish", admin, null, 200);
            postJson("/api/v1/dev/inventory/" + sku + "/init", admin, "{\"availableQty\":3}", 200);

            long failedCoupon = claimCoupon(admin, buyer, "scan-failed-" + runId);
            long samePageCoupon = claimCoupon(admin, buyer, "scan-same-page-" + runId);
            long nextPageCoupon = claimCoupon(admin, buyer, "scan-next-page-" + runId);
            String failed = checkout(buyer, sku, "scan-failed-" + runId, failedCoupon);
            String samePage = checkout(buyer, sku, "scan-same-page-" + runId, samePageCoupon);
            String nextPage = checkout(buyer, sku, "scan-next-page-" + runId, nextPageCoupon);

            String paymentNo = postJson("/api/v1/orders/" + failed + "/payments", buyer, null, 200)
                    .path("paymentNo").asText();
            JsonNode paidAtChannel = postJson("/api/v1/dev/payments/" + paymentNo + "/confirm?sendCallback=false",
                    buyer, null, 200);
            assertThat(paidAtChannel.path("channelOutcome").asText()).isEqualTo("SUCCEEDED");
            jdbc.update("UPDATE payment_record SET amount = amount + 1 WHERE payment_no = ?", paymentNo);

            // Put the anomalous order first, with a valid order on this page and another on the next page.
            LocalDateTime oldest = LocalDateTime.of(2000, 1, 1, 0, 0);
            jdbc.update("UPDATE trade_order SET expire_at = ? WHERE order_no = ?", oldest, failed);
            jdbc.update("UPDATE trade_order SET expire_at = ? WHERE order_no = ?", oldest.plusSeconds(1), samePage);
            jdbc.update("UPDATE trade_order SET expire_at = ? WHERE order_no = ?", oldest.plusSeconds(2), nextPage);
            scanner.scanAndCloseExpiredOrders(Instant.now());

            assertThat(orderStatus(failed)).isEqualTo("PENDING_PAYMENT");
            assertThat(couponStatus(failedCoupon)).isEqualTo("LOCKED");
            assertThat(releaseCount(failed)).isZero();
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM payment_exception_record WHERE order_no = ? AND reason_code = 'AMOUNT_MISMATCH'
                    """, Integer.class, failed)).isEqualTo(1);
            assertThat(orderStatus(samePage)).isEqualTo("CLOSED");
            assertThat(orderStatus(nextPage)).isEqualTo("CLOSED");
            assertThat(couponStatus(samePageCoupon)).isEqualTo("AVAILABLE");
            assertThat(couponStatus(nextPageCoupon)).isEqualTo("AVAILABLE");
            assertThat(inventory.getInventory(sku).orElseThrow().reservedQty()).isEqualTo(1);

            jdbc.update("UPDATE payment_record SET amount = amount - 1 WHERE payment_no = ?", paymentNo);
            scanner.scanAndCloseExpiredOrders(Instant.now());

            assertThat(orderStatus(failed)).isEqualTo("PAID");
            assertThat(couponStatus(failedCoupon)).isEqualTo("USED");
            assertThat(inventory.getInventory(sku).orElseThrow().reservedQty()).isZero();
            assertThat(inventory.getInventory(sku).orElseThrow().availableQty()).isEqualTo(2);
            assertThat(releaseCount(failed)).isZero();
            assertThat(releaseCount(samePage)).isEqualTo(1);
            assertThat(releaseCount(nextPage)).isEqualTo(1);
        } finally {
            messaging.setRelayEnabled(relayEnabled);
            messaging.setScanEnabled(scanEnabled);
        }
    }

    private String checkout(String buyer, long sku, String key, long couponId) throws Exception {
        JsonNode line = postJson("/api/v1/cart/items", buyer,
                "{\"skuId\":%d,\"quantity\":1}".formatted(sku), 201);
        String body = """
                {"items":[{"skuId":%d,"quantity":1,"cartVersion":%d}],"couponId":%d}
                """.formatted(sku, line.path("version").asLong(), couponId);
        MockHttpServletRequestBuilder request = post("/api/v1/orders")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        JsonNode order = json.readTree(mvc.perform(request).andExpect(status().isOk())
                .andExpect(jsonPath("$.discountAmount").value(490))
                .andExpect(jsonPath("$.payAmount").value(1000))
                .andReturn().getResponse().getContentAsString());
        String orderNo = order.path("orderNo").asText();
        mvc.perform(get("/api/v1/cart").header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.orderNo").value(orderNo));
        return orderNo;
    }

    private long claimCoupon(String admin, String buyer, String name) throws Exception {
        Instant now = Instant.now();
        JsonNode campaign = postJson("/api/v1/admin/coupons/campaigns", admin, """
                {"name":"%s","minSpendFen":1000,"discountFen":490,"totalCount":1,
                 "claimStartAt":"%s","claimEndAt":"%s","validFrom":"%s","validUntil":"%s"}
                """.formatted(name, now.minusSeconds(10), now.plusSeconds(120), now.minusSeconds(10),
                now.plusSeconds(300)), 201);
        return postJson("/api/v1/coupons/campaigns/" + campaign.path("campaignId").asLong() + "/claim",
                buyer, null, 201).path("couponId").asLong();
    }

    private String couponStatus(long couponId) {
        return jdbc.queryForObject("SELECT status FROM user_coupon WHERE id = ?", String.class, couponId);
    }

    private String token(String username, String role) throws Exception {
        return postJson("/api/v1/dev/auth/token", null,
                "{\"username\":\"%s\",\"role\":\"%s\"}".formatted(username, role), 200).path("token").asText();
    }

    private JsonNode postJson(String path, String token, String body, int statusCode) throws Exception {
        MockHttpServletRequestBuilder request = post(path);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return json.readTree(mvc.perform(request).andExpect(status().is(statusCode))
                .andReturn().getResponse().getContentAsString());
    }

    private int consumed(String orderNo) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM mq_consumed_event WHERE aggregate_id = ?",
                Integer.class, orderNo);
    }

    private int releaseCount(String orderNo) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM inventory_ledger WHERE biz_no = ? AND action_type = 'RELEASE'",
                Integer.class, orderNo);
    }

    private String orderStatus(String orderNo) {
        return jdbc.queryForObject("SELECT status FROM trade_order WHERE order_no = ?", String.class, orderNo);
    }

    private void await(BooleanSupplier condition) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (!condition.getAsBoolean()) {
            assertThat(Instant.now()).as("checkout reached its expected final state").isBefore(deadline);
            Thread.sleep(100);
        }
    }
}
