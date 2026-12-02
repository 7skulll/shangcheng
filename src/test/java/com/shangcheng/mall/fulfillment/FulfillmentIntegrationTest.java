package com.shangcheng.mall.fulfillment;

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
import com.shangcheng.mall.fulfillment.domain.FulfillmentException;
import com.shangcheng.mall.fulfillment.port.FulfillmentOutcome;
import com.shangcheng.mall.fulfillment.port.FulfillmentTransition;
import com.shangcheng.mall.fulfillment.port.OrderFulfillmentPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@DirtiesContext
class FulfillmentIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private OrderFulfillmentPort fulfillmentPort;

    @Test
    void addressBookKeepsOwnershipAndSingleDefault() throws Exception {
        String runId = UUID.randomUUID().toString();
        String owner = token("addr-owner-" + runId, "BUYER");
        String other = token("addr-other-" + runId, "BUYER");

        postJson("/api/v1/addresses", null, addressBody("张三", false), 401);

        JsonNode first = postJson("/api/v1/addresses", owner, addressBody("张三", false), 201);
        long firstId = first.path("addressId").asLong();
        assertThat(first.path("isDefault").asBoolean()).as("first address becomes default").isTrue();

        JsonNode second = postJson("/api/v1/addresses", owner, addressBody("李四", true), 201);
        long secondId = second.path("addressId").asLong();
        assertThat(second.path("isDefault").asBoolean()).isTrue();

        JsonNode list = getJson("/api/v1/addresses", owner, 200);
        assertThat(list).hasSize(2);
        assertThat(defaultCount(list)).as("only one default address").isEqualTo(1);
        assertThat(addressById(list, firstId).path("isDefault").asBoolean()).isFalse();

        mvc.perform(get("/api/v1/addresses/" + firstId).header(HttpHeaders.AUTHORIZATION, "Bearer " + other))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/addresses/" + firstId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + other)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(addressBody("越权", false)))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/addresses/" + firstId).header(HttpHeaders.AUTHORIZATION, "Bearer " + other))
                .andExpect(status().isNotFound());

        JsonNode updated = putJson("/api/v1/addresses/" + firstId, owner,
                addressBody("张三改", false), 200);
        assertThat(updated.path("receiverName").asText()).isEqualTo("张三改");
        assertThat(updated.path("isDefault").asBoolean()).isFalse();

        JsonNode promoted = postJson("/api/v1/addresses/" + firstId + "/default", owner, null, 200);
        assertThat(promoted.path("isDefault").asBoolean()).isTrue();
        list = getJson("/api/v1/addresses", owner, 200);
        assertThat(defaultCount(list)).isEqualTo(1);
        assertThat(addressById(list, firstId).path("isDefault").asBoolean()).isTrue();
        assertThat(addressById(list, secondId).path("isDefault").asBoolean()).isFalse();

        mvc.perform(delete("/api/v1/addresses/" + firstId).header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
                .andExpect(status().isNoContent());
        list = getJson("/api/v1/addresses", owner, 200);
        assertThat(list).hasSize(1);
        assertThat(list.get(0).path("addressId").asLong()).isEqualTo(secondId);
        assertThat(list.get(0).path("isDefault").asBoolean())
                .as("remaining address is promoted to default").isTrue();
    }

    @Test
    void concurrentFirstAddressesKeepOneDefault() throws Exception {
        String buyer = token("addr-race-" + UUID.randomUUID(), "BUYER");
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<JsonNode>> requests = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                int addressNumber = i;
                requests.add(pool.submit(() -> {
                    start.await();
                    return postJson("/api/v1/addresses", buyer, addressBody("收件人" + addressNumber, false), 201);
                }));
            }
            start.countDown();
            for (Future<JsonNode> request : requests) {
                assertThat(request.get(15, TimeUnit.SECONDS).path("addressId").asLong()).isPositive();
            }
        }
        JsonNode addresses = getJson("/api/v1/addresses", buyer, 200);
        assertThat(addresses).hasSize(8);
        assertThat(defaultCount(addresses)).isEqualTo(1);
    }

    @Test
    void shipmentRequiresAdminAndIsIdempotentPerWaybill() throws Exception {
        String runId = UUID.randomUUID().toString();
        String admin = token("ship-admin-" + runId, "ADMIN");
        String buyer = token("ship-buyer-" + runId, "BUYER");
        String orderNo = "SC006-SHIP-" + runId;

        when(fulfillmentPort.markShipped(anyString())).thenAnswer(invocation -> new FulfillmentTransition(
                invocation.getArgument(0), "SHIPPED", FulfillmentOutcome.APPLIED, Instant.now()));

        postJson("/api/v1/admin/orders/" + orderNo + "/ship", null, shipBody("SF", "SF1001"), 401);
        postJson("/api/v1/admin/orders/" + orderNo + "/ship", buyer, shipBody("SF", "SF1001"), 403);
        assertThat(shipmentCount(orderNo)).isZero();

        JsonNode shipped = postJson("/api/v1/admin/orders/" + orderNo + "/ship", admin,
                shipBody("SF", "SF1001"), 200);
        assertThat(shipped.path("orderNo").asText()).isEqualTo(orderNo);
        assertThat(shipped.path("orderStatus").asText()).isEqualTo("SHIPPED");
        assertThat(shipped.path("shippedAt").asText()).isNotBlank();
        assertThat(shipped.path("receivedAt").isNull()).isTrue();
        assertThat(shipmentCount(orderNo)).isEqualTo(1);
        assertThat(trackingNo(orderNo)).isEqualTo("SF1001");

        JsonNode retried = postJson("/api/v1/admin/orders/" + orderNo + "/ship", admin,
                shipBody("SF", "SF1001"), 200);
        assertThat(retried.path("shippedAt").asText())
                .as("retry returns the original shipment").isEqualTo(shipped.path("shippedAt").asText());
        assertThat(retried.path("receivedAt").isNull()).isTrue();
        assertThat(shipmentCount(orderNo)).isEqualTo(1);
        verify(fulfillmentPort, times(1)).markShipped(orderNo);

        JsonNode conflict = postJson("/api/v1/admin/orders/" + orderNo + "/ship", admin,
                shipBody("YTO", "YT2002"), 409);
        assertThat(conflict.path("code").asText()).isEqualTo("SHIPMENT_CONFLICT");
        assertThat(shipmentCount(orderNo)).isEqualTo(1);
        assertThat(trackingNo(orderNo)).isEqualTo("SF1001");
        verify(fulfillmentPort, times(1)).markShipped(orderNo);
    }

    @Test
    void shipmentRollsBackWhenTradeTransitionFails() throws Exception {
        String runId = UUID.randomUUID().toString();
        String admin = token("ship-fail-admin-" + runId, "ADMIN");
        String unpaid = "SC006-UNPAID-" + runId;
        String noAddress = "SC006-NOADDR-" + runId;

        when(fulfillmentPort.markShipped(eq(unpaid))).thenThrow(
                FulfillmentException.conflict("ORDER_NOT_PAID", "Order cannot transition to SHIPPED"));
        when(fulfillmentPort.markShipped(eq(noAddress))).thenThrow(
                FulfillmentException.conflict("ORDER_ADDRESS_MISSING", "Order has no address snapshot"));

        JsonNode unpaidResult = postJson("/api/v1/admin/orders/" + unpaid + "/ship", admin,
                shipBody("SF", "SF3001"), 409);
        assertThat(unpaidResult.path("code").asText()).isEqualTo("ORDER_NOT_PAID");
        assertThat(shipmentCount(unpaid)).as("failed transition leaves no shipment row").isZero();

        JsonNode noAddressResult = postJson("/api/v1/admin/orders/" + noAddress + "/ship", admin,
                shipBody("SF", "SF3002"), 409);
        assertThat(noAddressResult.path("code").asText()).isEqualTo("ORDER_ADDRESS_MISSING");
        assertThat(shipmentCount(noAddress)).isZero();
    }

    @Test
    void confirmReceiptIsOwnerScopedAndIdempotent() throws Exception {
        String runId = UUID.randomUUID().toString();
        String admin = token("recv-admin-" + runId, "ADMIN");
        String buyer = token("recv-buyer-" + runId, "BUYER");
        String other = token("recv-other-" + runId, "BUYER");
        long buyerId = userId(buyer);
        long otherId = userId(other);

        String orderNo = "SC006-RECV-" + runId;
        when(fulfillmentPort.markShipped(anyString())).thenAnswer(invocation -> new FulfillmentTransition(
                invocation.getArgument(0), "SHIPPED", FulfillmentOutcome.APPLIED, Instant.now()));
        postJson("/api/v1/admin/orders/" + orderNo + "/ship", admin, shipBody("JD", "JD9001"), 200);

        when(fulfillmentPort.findOrderOwnerId(orderNo)).thenReturn(java.util.Optional.of(buyerId));
        when(fulfillmentPort.confirmReceived(eq(buyerId), eq(orderNo))).thenReturn(
                new FulfillmentTransition(orderNo, "COMPLETED", FulfillmentOutcome.APPLIED, Instant.now()));
        when(fulfillmentPort.confirmReceived(eq(otherId), eq(orderNo))).thenThrow(
                FulfillmentException.forbidden("ORDER_FORBIDDEN", "Access denied to order"));

        postJson("/api/v1/orders/" + orderNo + "/confirm-receipt", null, null, 401);

        JsonNode received = postJson("/api/v1/orders/" + orderNo + "/confirm-receipt", buyer, null, 200);
        assertThat(received.path("orderStatus").asText()).isEqualTo("COMPLETED");
        assertThat(received.path("receivedAt").isNull()).isFalse();
        assertThat(receivedAt(orderNo)).isNotNull();

        String firstReceivedAt = received.path("receivedAt").asText();
        when(fulfillmentPort.confirmReceived(eq(buyerId), eq(orderNo))).thenReturn(
                new FulfillmentTransition(orderNo, "COMPLETED", FulfillmentOutcome.ALREADY_APPLIED,
                        Instant.parse(firstReceivedAt)));
        JsonNode duplicate = postJson("/api/v1/orders/" + orderNo + "/confirm-receipt", buyer, null, 200);
        assertThat(duplicate.path("receivedAt").asText())
                .as("repeated confirmation keeps the original received time").isEqualTo(firstReceivedAt);
        assertThat(receivedAt(orderNo)).isNotNull();

        JsonNode forbidden = postJson("/api/v1/orders/" + orderNo + "/confirm-receipt", other, null, 403);
        assertThat(forbidden.path("code").asText()).isEqualTo("ORDER_FORBIDDEN");

        getJson("/api/v1/orders/" + orderNo + "/shipment", buyer, 200);
        JsonNode otherView = getJson("/api/v1/orders/" + orderNo + "/shipment", other, 403);
        assertThat(otherView.path("code").asText()).isEqualTo("SHIPMENT_FORBIDDEN");
        getJson("/api/v1/orders/" + orderNo + "/shipment", admin, 200);
        mvc.perform(get("/api/v1/orders/" + orderNo + "/shipment")).andExpect(status().isUnauthorized());
    }

    @Test
    void concurrentReceiptRequestsReturnTheSamePersistedTimestamp() throws Exception {
        String runId = UUID.randomUUID().toString();
        String admin = token("receipt-race-admin-" + runId, "ADMIN");
        String buyer = token("receipt-race-buyer-" + runId, "BUYER");
        long buyerId = userId(buyer);
        String orderNo = "SC006-RECEIPT-RACE-" + runId;
        when(fulfillmentPort.markShipped(orderNo)).thenReturn(
                new FulfillmentTransition(orderNo, "SHIPPED", FulfillmentOutcome.APPLIED, Instant.now()));
        when(fulfillmentPort.confirmReceived(buyerId, orderNo)).thenAnswer(invocation -> {
            Thread.sleep(100);
            return new FulfillmentTransition(orderNo, "COMPLETED", FulfillmentOutcome.APPLIED, Instant.now());
        });
        postJson("/api/v1/admin/orders/" + orderNo + "/ship", admin, shipBody("SF", "SF9000"), 200);

        String receiptPath = "/api/v1/orders/" + orderNo + "/confirm-receipt";
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Future<JsonNode>> requests = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                requests.add(pool.submit(() -> {
                    start.await();
                    return postJson(receiptPath, buyer, null, 200);
                }));
            }
            start.countDown();
            String received = requests.getFirst().get(15, TimeUnit.SECONDS).path("receivedAt").asText();
            assertThat(received).isNotBlank();
            for (Future<JsonNode> request : requests) {
                assertThat(request.get(15, TimeUnit.SECONDS).path("receivedAt").asText()).isEqualTo(received);
            }
        }
        assertThat(receivedAt(orderNo)).isNotNull();
    }

    @Test
    void concurrentShipRequestsCreateExactlyOneShipment() throws Exception {
        String runId = UUID.randomUUID().toString();
        String admin = token("ship-race-admin-" + runId, "ADMIN");
        when(fulfillmentPort.markShipped(anyString())).thenAnswer(invocation -> new FulfillmentTransition(
                invocation.getArgument(0), "SHIPPED", FulfillmentOutcome.APPLIED, Instant.now()));

        String sameTrackingOrder = "SC006-RACE-SAME-" + runId;
        List<Integer> sameTracking = shipConcurrently(admin, sameTrackingOrder,
                List.of("SF7001", "SF7001", "SF7001", "SF7001"));
        assertThat(sameTracking).as("identical waybills all return the original shipment")
                .containsOnly(200);
        assertThat(shipmentCount(sameTrackingOrder)).isEqualTo(1);
        verify(fulfillmentPort, times(1)).markShipped(sameTrackingOrder);

        String distinctTrackingOrder = "SC006-RACE-DIFF-" + runId;
        List<Integer> distinctTracking = shipConcurrently(admin, distinctTrackingOrder,
                List.of("YT8001", "YT8002", "YT8003", "YT8004"));
        assertThat(distinctTracking.stream().filter(code -> code == 200).count())
                .as("exactly one waybill wins").isEqualTo(1);
        assertThat(distinctTracking.stream().filter(code -> code == 409).count()).isEqualTo(3);
        assertThat(shipmentCount(distinctTrackingOrder)).isEqualTo(1);
    }

    private List<Integer> shipConcurrently(String token, String orderNo, List<String> trackingNos)
            throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(trackingNos.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (String trackingNo : trackingNos) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return mvc.perform(post("/api/v1/admin/orders/" + orderNo + "/ship")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(shipBody("SF", trackingNo)))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(30, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private static int defaultCount(JsonNode list) {
        int count = 0;
        for (JsonNode node : list) {
            if (node.path("isDefault").asBoolean()) {
                count++;
            }
        }
        return count;
    }

    private static JsonNode addressById(JsonNode list, long addressId) {
        for (JsonNode node : list) {
            if (node.path("addressId").asLong() == addressId) {
                return node;
            }
        }
        throw new AssertionError("address not found in list: " + addressId);
    }

    private static String addressBody(String receiverName, boolean isDefault) {
        return """
                {"receiverName":"%s","receiverPhone":"13800000000","province":"浙江省","city":"杭州市",
                 "district":"西湖区","detail":"文三路 1 号","isDefault":%s}
                """.formatted(receiverName, isDefault);
    }

    private static String shipBody(String carrier, String trackingNo) {
        return """
                {"carrier":"%s","trackingNo":"%s"}
                """.formatted(carrier, trackingNo);
    }

    private String token(String username, String role) throws Exception {
        return postJson("/api/v1/dev/auth/token", null,
                "{\"username\":\"%s\",\"role\":\"%s\"}".formatted(username, role), 200)
                .path("token").asText();
    }

    private long userId(String token) throws Exception {
        return json.readTree(mvc.perform(get("/api/v1/dev/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("userId").asLong();
    }

    private JsonNode postJson(String path, String token, String body, int statusCode) throws Exception {
        MockHttpServletRequestBuilder request = post(path);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return body(mvc.perform(request).andExpect(status().is(statusCode)).andReturn());
    }

    private JsonNode putJson(String path, String token, String body, int statusCode) throws Exception {
        MockHttpServletRequestBuilder request = put(path)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        return body(mvc.perform(request).andExpect(status().is(statusCode)).andReturn());
    }

    private JsonNode getJson(String path, String token, int statusCode) throws Exception {
        MockHttpServletRequestBuilder request = get(path);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return body(mvc.perform(request).andExpect(status().is(statusCode)).andReturn());
    }

    private JsonNode body(MvcResult result) throws Exception {
        String content = result.getResponse().getContentAsString();
        return content.isBlank() ? json.createObjectNode() : json.readTree(content);
    }

    private int shipmentCount(String orderNo) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM shipment WHERE order_no = ?", Integer.class, orderNo);
    }

    private String trackingNo(String orderNo) {
        return jdbc.queryForObject("SELECT tracking_no FROM shipment WHERE order_no = ?", String.class, orderNo);
    }

    private Object receivedAt(String orderNo) {
        return jdbc.queryForObject("SELECT received_at FROM shipment WHERE order_no = ?", Object.class, orderNo);
    }
}
