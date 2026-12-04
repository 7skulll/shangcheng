package com.shangcheng.mall.integration;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.catalog.service.CatalogService;
import com.shangcheng.mall.governance.config.GovernanceProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class CouponFulfillmentCheckoutIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private GovernanceProperties governance;
    @MockitoSpyBean
    private CatalogService catalog;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void oneCartVersionCreatesOnlyOneOrderWithDistinctConcurrentKeys(boolean skuLockEnabled) throws Exception {
        String runId = UUID.randomUUID().toString();
        String admin = token("admin-" + runId, "ADMIN");
        String buyer = token("buyer-" + runId, "BUYER");
        JsonNode product = call(post("/api/v1/admin/products"), admin, """
                {"name":"Checkout race","skus":[{"skuCode":"%s","skuName":"Default","priceFen":2000}]}
                """.formatted(runId), 201);
        long skuId = product.path("skus").get(0).path("skuId").asLong();
        call(post("/api/v1/admin/products/" + product.path("productId").asLong() + "/publish"), admin, null, 200);
        call(post("/api/v1/dev/inventory/" + skuId + "/init"), admin, "{\"availableQty\":3}", 200);
        long version = call(post("/api/v1/cart/items"), buyer,
                "{\"skuId\":%d,\"quantity\":1}".formatted(skuId), 201).path("version").asLong();
        long buyerId = call(get("/api/v1/dev/auth/me"), buyer, null, 200).path("userId").asLong();
        String body = """
                {"items":[{"skuId":%d,"quantity":1,"cartVersion":%d}]}
                """.formatted(skuId, version);
        String firstKey = "race-first-" + runId;
        String secondKey = "race-second-" + runId;

        // Catalog lookup follows real Redis cart validation and precedes both SQL transactions.
        var bothValidated = new CyclicBarrier(2);
        var catalogReads = new AtomicInteger();
        doAnswer(invocation -> {
            if (catalogReads.getAndIncrement() < 2) {
                bothValidated.await(10, TimeUnit.SECONDS);
            }
            return invocation.callRealMethod();
        }).when(catalog).getSkuSnapshotsFromDb(List.of(skuId));

        boolean previousSkuLock = governance.getLock().isOrderCreateEnabled();
        governance.getLock().setOrderCreateEnabled(skuLockEnabled);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> mvc.perform(checkoutRequest(buyer, firstKey, body)).andReturn());
            var second = executor.submit(() -> mvc.perform(checkoutRequest(buyer, secondKey, body)).andReturn());
            var firstResponse = first.get(15, TimeUnit.SECONDS).getResponse();
            var secondResponse = second.get(15, TimeUnit.SECONDS).getResponse();
            assertThat(List.of(firstResponse.getStatus(), secondResponse.getStatus()))
                    .containsExactlyInAnyOrder(200, 409);
            boolean firstWon = firstResponse.getStatus() == 200;
            var success = firstWon ? firstResponse : secondResponse;
            var rejection = firstWon ? secondResponse : firstResponse;
            assertThat(json.readTree(rejection.getContentAsString()).path("code").asText()).isEqualTo("CART_MISMATCH");
            String orderNo = json.readTree(success.getContentAsString()).path("orderNo").asText();
            String winnerKey = firstWon ? firstKey : secondKey;
            String retryOrderNo = json.readTree(mvc.perform(checkoutRequest(buyer, winnerKey, body))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("orderNo").asText();
            assertThat(retryOrderNo).isEqualTo(orderNo).isNotBlank();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order WHERE user_id = ?", Integer.class, buyerId))
                    .isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT reserved_qty FROM sku_inventory WHERE sku_id = ?", Integer.class, skuId))
                    .isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = ?", Integer.class, orderNo))
                    .isEqualTo(1);
        } finally {
            governance.getLock().setOrderCreateEnabled(previousSkuLock);
        }
    }

    @Test
    void realAddressAndFulfillmentAdaptersKeepOrderAndShipmentConsistent() throws Exception {
        String runId = UUID.randomUUID().toString();
        String admin = token("admin-" + runId, "ADMIN");
        String buyer = token("buyer-" + runId, "BUYER");
        String other = token("other-" + runId, "BUYER");

        JsonNode product = call(post("/api/v1/admin/products"), admin, """
                {"name":"Fulfillment smoke","skus":[{"skuCode":"%s","skuName":"Default","priceFen":2000}]}
                """.formatted(runId), 201);
        long skuId = product.path("skus").get(0).path("skuId").asLong();
        call(post("/api/v1/admin/products/" + product.path("productId").asLong() + "/publish"), admin, null, 200);
        call(post("/api/v1/dev/inventory/" + skuId + "/init"), admin, "{\"availableQty\":3}", 200);

        long addressId = call(post("/api/v1/addresses"), buyer, address("旧地址"), 201).path("addressId").asLong();
        long foreignAddress = call(post("/api/v1/addresses"), other, address("其他买家的地址"), 201)
                .path("addressId").asLong();
        long couponId = claimCoupon(admin, buyer, runId);

        JsonNode item = call(post("/api/v1/cart/items"), buyer,
                "{\"skuId\":%d,\"quantity\":1}".formatted(skuId), 201);
        long version = item.path("version").asLong();
        String idempotencyKey = "checkout-" + runId;
        JsonNode foreign = order(buyer, skuId, version, couponId, foreignAddress, idempotencyKey, 404);
        assertThat(foreign.path("code").asText()).isEqualTo("ADDRESS_NOT_FOUND");
        assertThat(couponStatus(couponId)).isEqualTo("AVAILABLE");

        JsonNode bought = order(buyer, skuId, version, couponId, addressId, idempotencyKey, 200);
        String orderNo = bought.path("orderNo").asText();
        assertThat(bought.path("discountAmount").asLong()).isEqualTo(500);
        assertThat(bought.path("payAmount").asLong()).isEqualTo(1500);
        assertThat(couponStatus(couponId)).isEqualTo("LOCKED");

        call(put("/api/v1/addresses/" + addressId), buyer, address("已更新地址"), 200);
        JsonNode detail = call(get("/api/v1/orders/" + orderNo), buyer, null, 200);
        assertThat(detail.path("address").path("receiverAddress").asText()).contains("旧地址");

        String shipPath = "/api/v1/admin/orders/" + orderNo + "/ship";
        String waybill = "{\"carrier\":\"SF\",\"trackingNo\":\"SC007-1101\"}";
        assertThat(call(post(shipPath), admin, waybill, 409).path("code").asText()).isEqualTo("ORDER_NOT_PAID");
        assertThat(shipmentCount(orderNo)).isZero();

        String payPath = "/api/v1/dev/orders/" + orderNo + "/mock-pay";
        String paymentNo = call(post(payPath), buyer, null, 200).path("paymentNo").asText();
        assertThat(couponStatus(couponId)).isEqualTo("USED");
        JsonNode shipped = call(post(shipPath), admin, waybill, 200);
        assertThat(shipped.path("orderStatus").asText()).isEqualTo("SHIPPED");
        assertThat(shipped.path("receivedAt").isNull()).isTrue();
        assertThat(call(post(shipPath), admin, waybill, 200).path("shippedAt")).isEqualTo(shipped.path("shippedAt"));
        assertThat(call(post(shipPath), admin, waybill.replace("1101", "1102"), 409).path("code").asText())
                .isEqualTo("SHIPMENT_CONFLICT");
        assertThat(shipmentCount(orderNo)).isEqualTo(1);

        String receiptPath = "/api/v1/orders/" + orderNo + "/confirm-receipt";
        assertThat(call(post(receiptPath), other, null, 403).path("code").asText()).isEqualTo("ORDER_FORBIDDEN");
        JsonNode receipt = call(post(receiptPath), buyer, null, 200);
        assertThat(receipt.path("orderStatus").asText()).isEqualTo("COMPLETED");
        assertThat(receipt.path("receivedAt").isTextual()).isTrue();
        assertThat(call(post(receiptPath), buyer, null, 200).path("receivedAt")).isEqualTo(receipt.path("receivedAt"));
        assertThat(call(post(shipPath), admin, waybill, 200).path("orderStatus").asText()).isEqualTo("COMPLETED");
        assertThat(call(post(payPath), buyer, null, 200).path("paymentNo").asText()).isEqualTo(paymentNo);

        String shipmentPath = "/api/v1/orders/" + orderNo + "/shipment";
        assertThat(call(get(shipmentPath), buyer, null, 200).path("receivedAt")).isEqualTo(receipt.path("receivedAt"));
        call(get(shipmentPath), admin, null, 200);
        call(get(shipmentPath), other, null, 403);
        assertThat(call(get("/api/v1/orders/" + orderNo), buyer, null, 200).path("status").asText())
                .isEqualTo("COMPLETED");

        JsonNode secondItem = call(post("/api/v1/cart/items"), buyer,
                "{\"skuId\":%d,\"quantity\":1}".formatted(skuId), 201);
        String withoutAddress = order(buyer, skuId, secondItem.path("version").asLong(), null, null,
                "no-address-" + runId, 200).path("orderNo").asText();
        call(post("/api/v1/dev/orders/" + withoutAddress + "/mock-pay"), buyer, null, 200);
        JsonNode rejected = call(post("/api/v1/admin/orders/" + withoutAddress + "/ship"), admin, waybill, 409);
        assertThat(rejected.path("code").asText()).isEqualTo("ORDER_ADDRESS_MISSING");
        assertThat(shipmentCount(withoutAddress)).isZero();
        assertThat(call(get("/api/v1/orders/" + withoutAddress), buyer, null, 200).path("status").asText())
                .isEqualTo("PAID");
    }

    private JsonNode order(String token, long skuId, long version, Long couponId, Long addressId,
                           String idempotencyKey, int expectedStatus) throws Exception {
        String body = """
                {"items":[{"skuId":%d,"quantity":1,"cartVersion":%d}],"couponId":%s,"addressId":%s}
                """.formatted(skuId, version, couponId, addressId);
        return call(post("/api/v1/orders").header("Idempotency-Key", idempotencyKey), token, body, expectedStatus);
    }

    private static MockHttpServletRequestBuilder checkoutRequest(String token, String idempotencyKey, String body) {
        return post("/api/v1/orders")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private long claimCoupon(String admin, String buyer, String runId) throws Exception {
        Instant now = Instant.now();
        JsonNode campaign = call(post("/api/v1/admin/coupons/campaigns"), admin, """
                {"name":"%s","minSpendFen":1500,"discountFen":500,"totalCount":1,
                 "claimStartAt":"%s","claimEndAt":"%s","validFrom":"%s","validUntil":"%s"}
                """.formatted(runId, now.minusSeconds(10), now.plusSeconds(120), now.minusSeconds(10),
                now.plusSeconds(300)), 201);
        return call(post("/api/v1/coupons/campaigns/" + campaign.path("campaignId").asLong() + "/claim"),
                buyer, null, 201).path("couponId").asLong();
    }

    private static String address(String detail) {
        return """
                {"receiverName":"测试买家","receiverPhone":"13800000000","province":"浙江省","city":"杭州市",
                 "district":"西湖区","detail":"%s"}
                """.formatted(detail);
    }

    private String token(String name, String role) throws Exception {
        return call(post("/api/v1/dev/auth/token"), null,
                "{\"username\":\"%s\",\"role\":\"%s\"}".formatted(name, role), 200).path("token").asText();
    }

    private JsonNode call(MockHttpServletRequestBuilder request, String token, String body, int expectedStatus)
            throws Exception {
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return json.readTree(mvc.perform(request).andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString());
    }

    private String couponStatus(long couponId) {
        return jdbc.queryForObject("SELECT status FROM user_coupon WHERE id = ?", String.class, couponId);
    }

    private int shipmentCount(String orderNo) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM shipment WHERE order_no = ?", Integer.class, orderNo);
    }
}
