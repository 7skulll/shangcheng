package com.shangcheng.mall.integration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.cart.service.RedisCartService;
import com.shangcheng.mall.coupon.domain.UserCouponStatus;
import com.shangcheng.mall.coupon.mapper.UserCouponMapper;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.RefundStatus;
import com.shangcheng.mall.order.mapper.TradeOrderItemMapper;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.payment.mapper.PaymentRecordMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "MALL_DB_PASSWORD", matches = ".+")
class AftersaleReviewEndToEndIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private InventoryApplicationService inventoryService;

    @Autowired
    private RedisCartService redisCartService;

    @Autowired
    private UserCouponMapper userCouponMapper;

    @Autowired
    private PaymentRecordMapper paymentRecordMapper;

    @Autowired
    private TradeOrderMapper orderMapper;

    @Autowired
    private TradeOrderItemMapper orderItemMapper;

    @Test
    void zeroPaidOrderCannotCreateAnUnrefundableAftersaleHold() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc010_free_admin_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc010_free_buyer_" + suffix, "BUYER");
        ProductSku ids = createPublishedProductSku(admin.token(), suffix, 0);
        inventoryService.initializeInventory(ids.skuId(), 1);
        long addressId = createBuyerAddress(buyer.token(), "Test Buyer", "13800138010");
        String orderNo = checkoutAndPay(
                buyer.token(), buyer.userId(), ids.skuId(), 1, null, addressId, "sc010-free-" + suffix);

        mockMvc.perform(post("/api/v1/aftersales")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderNo":"%s","type":"REFUND_ONLY","reason":"zero amount"}
                                """.formatted(orderNo)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AFTERSALE_NOT_ELIGIBLE"));
        assertThat(orderMapper.findByOrderNo(orderNo).getActiveAftersaleNo()).isNull();
    }

    @Test
    void endToEndCouponRefundOnlyRejectionRetryAndShipRace() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc010_adm1_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc010_buy1_" + suffix, "BUYER");
        TokenInfo other = issueToken("sc010_oth1_" + suffix, "BUYER");

        ProductSku ids = createPublishedProductSku(admin.token(), suffix, 10000L);
        inventoryService.initializeInventory(ids.skuId(), 20);

        Instant now = Instant.now();
        MvcResult campRes = mockMvc.perform(post("/api/v1/admin/coupons/campaigns")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "SC010 Coupon %s",
                                  "minSpendFen": 10000,
                                  "discountFen": 2000,
                                  "totalCount": 5,
                                  "claimStartAt": "%s",
                                  "claimEndAt": "%s",
                                  "validFrom": "%s",
                                  "validUntil": "%s"
                                }
                                """.formatted(suffix, now.minusSeconds(60), now.plusSeconds(3600),
                                now.minusSeconds(60), now.plusSeconds(7200))))
                .andExpect(status().isCreated())
                .andReturn();
        long campaignId = objectMapper.readTree(campRes.getResponse().getContentAsString()).get("campaignId").asLong();

        long couponId = objectMapper.readTree(mockMvc.perform(post("/api/v1/coupons/campaigns/{id}/claim", campaignId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString())
                .get("couponId").asLong();

        long addressId = createBuyerAddress(buyer.token(), "Zhang San", "13800138010");

        try {
            String orderNo = checkoutAndPay(buyer.token(), buyer.userId(), ids.skuId(), 2, couponId, addressId, "sc010-c1-" + suffix);
            assertThat(inventoryService.getInventory(ids.skuId()).orElseThrow().availableQty()).isEqualTo(18);

            // Cross-account apply rejected with 403
            mockMvc.perform(post("/api/v1/aftersales")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + other.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"orderNo": "%s", "type": "REFUND_ONLY", "reason": "cross user"}
                                    """.formatted(orderNo)))
                    .andExpect(status().isForbidden());

            // Buyer applies REFUND_ONLY -> holds order -> admin ship blocked (409)
            String as1 = objectMapper.readTree(mockMvc.perform(post("/api/v1/aftersales")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"orderNo": "%s", "type": "REFUND_ONLY", "reason": "changed mind"}
                                            """.formatted(orderNo)))
                            .andExpect(status().isCreated())
                            .andExpect(jsonPath("$.refundAmount").value(18000))
                            .andReturn().getResponse().getContentAsString())
                    .get("aftersaleNo").asText();

            mockMvc.perform(post("/api/v1/admin/orders/{orderNo}/ship", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"carrier": "SF", "trackingNo": "SF-BLOCKED-%s"}
                                    """.formatted(suffix)))
                    .andExpect(status().isConflict());

            // The temporary trade-only endpoint must not bypass aftersale approval.
            mockMvc.perform(post("/api/v1/dev/refunds/mock-execute")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"orderNo": "%s", "aftersaleNo": "%s"}
                                    """.formatted(orderNo, as1)))
                    .andExpect(status().isNotFound());
            mockMvc.perform(post("/api/v1/dev/aftersales/{as}/mock-refund", as1)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("AFTERSALE_STATE_CONFLICT"));
            assertThat(inventoryService.getInventory(ids.skuId()).orElseThrow().availableQty()).isEqualTo(18);

            // Admin rejects -> releases hold -> buyer can re-apply
            mockMvc.perform(post("/api/v1/admin/aftersales/{as}/reject", as1)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"note\": \"reject first\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("REJECTED"));
            assertThat(orderMapper.findByOrderNo(orderNo).getActiveAftersaleNo()).isNull();

            // Re-apply -> approve -> fail refund -> retry refund succeeds with same refundNo -> restocks once
            String as2 = objectMapper.readTree(mockMvc.perform(post("/api/v1/aftersales")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"orderNo": "%s", "type": "REFUND_ONLY", "reason": "re-apply"}
                                            """.formatted(orderNo)))
                            .andExpect(status().isCreated())
                            .andReturn().getResponse().getContentAsString())
                    .get("aftersaleNo").asText();

            mockMvc.perform(post("/api/v1/admin/aftersales/{as}/approve", as2)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("REFUND_PENDING"));

            String refundNo = objectMapper.readTree(mockMvc.perform(post("/api/v1/dev/aftersales/{as}/mock-refund", as2)
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"simulateFailure\": true, \"failureReason\": \"channel busy\"}"))
                            .andExpect(status().isOk())
                            .andExpect(jsonPath("$.status").value("REFUND_PENDING"))
                            .andReturn().getResponse().getContentAsString())
                    .get("refundNo").asText();
            assertThat(inventoryService.getInventory(ids.skuId()).orElseThrow().availableQty()).isEqualTo(18);

            mockMvc.perform(post("/api/v1/dev/aftersales/{as}/mock-refund", as2)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isForbidden());
            CountDownLatch refundStart = new CountDownLatch(1);
            try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
                List<Future<?>> retries = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    retries.add(pool.submit(() -> {
                        refundStart.await();
                        mockMvc.perform(post("/api/v1/dev/aftersales/{as}/mock-refund", as2)
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("REFUNDED"))
                                .andExpect(jsonPath("$.refundNo").value(refundNo))
                                .andExpect(jsonPath("$.refundAmount").value(18000));
                        return null;
                    }));
                }
                refundStart.countDown();
                for (Future<?> retry : retries) {
                    retry.get(15, TimeUnit.SECONDS);
                }
            }

            // Repeat refund idempotent; stock restored 18 -> 20 once; coupon stays USED; payment keeps 18000; shipping blocked
            mockMvc.perform(post("/api/v1/dev/aftersales/{as}/mock-refund", as2)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("REFUNDED"))
                    .andExpect(jsonPath("$.refundNo").value(refundNo));
            assertThat(inventoryService.getInventory(ids.skuId()).orElseThrow().availableQty()).isEqualTo(20);
            assertThat(userCouponMapper.selectById(couponId).getStatus()).isEqualTo(UserCouponStatus.USED.name());
            assertThat(paymentRecordMapper.findByOrderNo(orderNo).getAmount()).isEqualTo(18000L);
            assertThat(orderMapper.findByOrderNo(orderNo).getRefundStatus()).isEqualTo(RefundStatus.REFUNDED.name());

            mockMvc.perform(post("/api/v1/admin/orders/{orderNo}/ship", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"carrier": "SF", "trackingNo": "SF-AFTER-REFUND-%s"}
                                    """.formatted(suffix)))
                    .andExpect(status().isConflict());

            // Real HTTP race: ship vs REFUND_ONLY apply across 5 paid orders -> strictly 1 wins per order
            for (int round = 0; round < 5; round++) {
                String raceOrderNo = checkoutAndPay(
                        buyer.token(), buyer.userId(), ids.skuId(), 1, null, addressId, "sc010-race-" + suffix + "-" + round);
                ExecutorService pool = Executors.newFixedThreadPool(2);
                CountDownLatch start = new CountDownLatch(1);
                String tracking = "SF-RACE-" + suffix + "-" + round;
                try {
                    Future<Integer> shipFuture = pool.submit(() -> {
                        start.await();
                        return mockMvc.perform(post("/api/v1/admin/orders/{orderNo}/ship", raceOrderNo)
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"carrier": "SF", "trackingNo": "%s"}
                                                """.formatted(tracking)))
                                .andReturn().getResponse().getStatus();
                    });
                    Future<Integer> applyFuture = pool.submit(() -> {
                        start.await();
                        return mockMvc.perform(post("/api/v1/aftersales")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"orderNo": "%s", "type": "REFUND_ONLY", "reason": "race"}
                                                """.formatted(raceOrderNo)))
                                .andReturn().getResponse().getStatus();
                    });
                    start.countDown();
                    int shipCode = shipFuture.get(15, TimeUnit.SECONDS);
                    int applyCode = applyFuture.get(15, TimeUnit.SECONDS);

                    boolean shipWon = (shipCode == 200 || shipCode == 201) && applyCode == 409;
                    boolean applyWon = applyCode == 201 && shipCode == 409;
                    assertThat(shipWon || applyWon)
                            .as("Exactly one of ship(%d) or apply(%d) must win", shipCode, applyCode)
                            .isTrue();
                    var persisted = orderMapper.findByOrderNo(raceOrderNo);
                    if (shipWon) {
                        assertThat(persisted.getStatus()).isEqualTo(OrderStatus.SHIPPED.name());
                        assertThat(persisted.getActiveAftersaleNo()).isNull();
                    } else {
                        assertThat(persisted.getStatus()).isEqualTo(OrderStatus.PAID.name());
                        assertThat(persisted.getActiveAftersaleNo()).isNotNull();
                    }
                } finally {
                    pool.shutdownNow();
                }
            }
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    @Test
    void endToEndReturnAndRefundWithItemReviewPreservedAfterRefund() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc010_adm2_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc010_buy2_" + suffix, "BUYER");
        TokenInfo other = issueToken("sc010_oth2_" + suffix, "BUYER");

        ProductSku ids = createPublishedProductSku(admin.token(), suffix, 12000L);
        inventoryService.initializeInventory(ids.skuId(), 10);
        long addressId = createBuyerAddress(buyer.token(), "Li Si", "13800138020");

        try {
            String orderNo = checkoutAndPay(buyer.token(), buyer.userId(), ids.skuId(), 2, null, addressId, "sc010-ret-" + suffix);
            assertThat(inventoryService.getInventory(ids.skuId()).orElseThrow().availableQty()).isEqualTo(8);

            // Admin ships -> buyer confirms receipt
            mockMvc.perform(post("/api/v1/admin/orders/{orderNo}/ship", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"carrier": "JD", "trackingNo": "JD-RET-%s"}
                                    """.formatted(suffix)))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/orders/{orderNo}/confirm-receipt", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk());

            long orderItemId = orderItemMapper.findByOrderNoOrderBySkuId(orderNo).get(0).getId();

            // Other buyer cannot review (403); owner submits review (201); duplicate review (409)
            mockMvc.perform(post("/api/v1/orders/{orderNo}/items/{itemId}/reviews", orderNo, orderItemId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + other.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"rating\": 5, \"content\": \"not mine\"}"))
                    .andExpect(status().isForbidden());

            mockMvc.perform(post("/api/v1/orders/{orderNo}/items/{itemId}/reviews", orderNo, orderItemId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"rating\": 5, \"content\": \"质量很好\"}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.rating").value(5));

            mockMvc.perform(post("/api/v1/orders/{orderNo}/items/{itemId}/reviews", orderNo, orderItemId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"rating\": 4, \"content\": \"重复评价\"}"))
                    .andExpect(status().isConflict());

            // Return & refund flow: apply -> approve -> submit return shipment -> accept return (restocks once) -> refund fail/retry (no double restock)
            String asNo = objectMapper.readTree(mockMvc.perform(post("/api/v1/aftersales")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"orderNo": "%s", "type": "RETURN_AND_REFUND", "reason": "size mismatch"}
                                            """.formatted(orderNo)))
                            .andExpect(status().isCreated())
                            .andReturn().getResponse().getContentAsString())
                    .get("aftersaleNo").asText();

            mockMvc.perform(post("/api/v1/admin/aftersales/{as}/approve", asNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("RETURN_PENDING"));

            mockMvc.perform(post("/api/v1/aftersales/{as}/return-shipment", asNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"carrier": "SF", "trackingNo": "SF-BACK-%s"}
                                    """.formatted(suffix)))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/admin/aftersales/{as}/return-acceptance", asNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("REFUND_PENDING"));
            assertThat(inventoryService.getInventory(ids.skuId()).orElseThrow().availableQty()).isEqualTo(10);

            // Repeat return acceptance does NOT double-restock
            mockMvc.perform(post("/api/v1/admin/aftersales/{as}/return-acceptance", asNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("REFUND_PENDING"));
            assertThat(inventoryService.getInventory(ids.skuId()).orElseThrow().availableQty()).isEqualTo(10);

            // Refund fails once, then retries and succeeds without restocking again
            String refundNo = objectMapper.readTree(mockMvc.perform(post("/api/v1/dev/aftersales/{as}/mock-refund", asNo)
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"simulateFailure\": true, \"failureReason\": \"timeout\"}"))
                            .andExpect(status().isOk())
                            .andExpect(jsonPath("$.status").value("REFUND_PENDING"))
                            .andReturn().getResponse().getContentAsString())
                    .get("refundNo").asText();

            mockMvc.perform(post("/api/v1/dev/aftersales/{as}/mock-refund", asNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"simulateFailure\": false}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("REFUNDED"))
                    .andExpect(jsonPath("$.refundNo").value(refundNo));
            assertThat(inventoryService.getInventory(ids.skuId()).orElseThrow().availableQty()).isEqualTo(10);

            // Public product reviews still retain the published review with no private fields
            JsonNode reviews = objectMapper.readTree(mockMvc.perform(get("/api/v1/products/{id}/reviews", ids.productId()))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
            assertThat(reviews.get("items")).hasSize(1);
            assertThat(reviews.get("items").get(0).get("content").asText()).isEqualTo("质量很好");
            assertThat(reviews.get("items").get(0).has("orderNo")).isFalse();
            assertThat(reviews.get("items").get(0).has("userId")).isFalse();
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    private String checkoutAndPay(String buyerToken, long buyerId, long skuId, int qty,
                                  Long couponId, long addressId, String idemKey) throws Exception {
        var cartItem = redisCartService.addItem(buyerId, skuId, qty);
        String body = couponId == null
                ? """
                  {"items": [{"skuId": %d, "quantity": %d, "cartVersion": %d}], "addressId": %d}
                  """.formatted(skuId, qty, cartItem.version(), addressId)
                : """
                  {"items": [{"skuId": %d, "quantity": %d, "cartVersion": %d}], "couponId": %d, "addressId": %d}
                  """.formatted(skuId, qty, cartItem.version(), couponId, addressId);
        String orderNo = objectMapper.readTree(mockMvc.perform(post("/api/v1/orders")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                                .header("Idempotency-Key", idemKey)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString())
                .get("orderNo").asText();
        mockMvc.perform(post("/api/v1/dev/orders/{orderNo}/mock-pay", orderNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isOk());
        return orderNo;
    }

    private long createBuyerAddress(String buyerToken, String receiverName, String phone) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/addresses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "receiverName": "%s",
                                  "receiverPhone": "%s",
                                  "province": "Guangdong",
                                  "city": "Shenzhen",
                                  "district": "Nanshan",
                                  "detail": "Keji Rd 100",
                                  "isDefault": true
                                }
                                """.formatted(receiverName, phone)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("addressId").asLong();
    }

    private ProductSku createPublishedProductSku(String adminToken, String suffix, long priceFen) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "SC010 Product %s",
                                  "description": "Integration product",
                                  "skus": [{"skuCode": "SC010-%s", "skuName": "Default", "priceFen": %d}]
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
        return new ProductSku(productId, skuId);
    }

    private TokenInfo issueToken(String username, String role) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/dev/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username": "%s", "role": "%s"}
                                """.formatted(username, role)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        return new TokenInfo(json.get("token").asText(), json.get("user").get("userId").asLong());
    }

    private record TokenInfo(String token, long userId) {
    }

    private record ProductSku(long productId, long skuId) {
    }
}
