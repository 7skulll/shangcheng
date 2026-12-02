package com.shangcheng.mall.aftersale;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.aftersale.domain.AftersaleException;
import com.shangcheng.mall.aftersale.domain.AftersaleType;
import com.shangcheng.mall.aftersale.port.AftersaleHold;
import com.shangcheng.mall.aftersale.port.AftersaleOrderView;
import com.shangcheng.mall.aftersale.port.AftersaleRelease;
import com.shangcheng.mall.aftersale.port.AftersaleRestock;
import com.shangcheng.mall.aftersale.port.RefundOutcome;
import com.shangcheng.mall.aftersale.port.TradeAftersalePort;
import com.shangcheng.mall.review.domain.ReviewException;
import com.shangcheng.mall.review.port.OrderReviewPort;
import com.shangcheng.mall.review.port.ReviewableItem;
import com.shangcheng.mall.review.port.ReviewableOrder;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@DirtiesContext
class AftersaleReviewIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private TradeAftersalePort tradePort;

    @MockitoBean
    private OrderReviewPort orderReviewPort;

    @Test
    void applyChecksEligibilityOwnershipAndRollsBackFailedHold() throws Exception {
        String runId = UUID.randomUUID().toString();
        String buyer = token("as-buyer-" + runId, "BUYER");
        String other = token("as-other-" + runId, "BUYER");
        long buyerId = userId(buyer);
        long otherId = userId(other);

        String paidOrder = "SC009-PAID-" + runId;
        when(tradePort.loadOrder(eq(buyerId), eq(paidOrder)))
                .thenReturn(paidOrderView(paidOrder, buyerId, "PAID", true, false));
        when(tradePort.loadOrder(eq(otherId), eq(paidOrder)))
                .thenThrow(AftersaleException.forbidden("ORDER_FORBIDDEN", "Access denied to order"));
        when(tradePort.hold(eq(buyerId), eq(paidOrder), anyString(), eq(AftersaleType.REFUND_ONLY)))
                .thenAnswer(invocation -> new AftersaleHold(paidOrder, invocation.getArgument(2), "PAID",
                        1490L, "CNY", "PAY-1", false));

        postJson("/api/v1/aftersales", null, applyBody(paidOrder, "REFUND_ONLY"), 401);

        JsonNode forbidden = postJson("/api/v1/aftersales", other, applyBody(paidOrder, "REFUND_ONLY"), 403);
        assertThat(forbidden.path("code").asText()).isEqualTo("ORDER_FORBIDDEN");

        JsonNode ticket = postJson("/api/v1/aftersales", buyer, applyBody(paidOrder, "REFUND_ONLY"), 201);
        assertThat(ticket.path("status").asText()).isEqualTo("REQUESTED");
        assertThat(ticket.path("refundAmount").asLong()).isEqualTo(1490L);
        assertThat(ticket.path("type").asText()).isEqualTo("REFUND_ONLY");
        assertThat(ticket.path("aftersaleNo").asText()).startsWith("AS");
        assertThat(ticketCount(paidOrder)).isEqualTo(1);

        JsonNode duplicate = postJson("/api/v1/aftersales", buyer, applyBody(paidOrder, "REFUND_ONLY"), 409);
        assertThat(duplicate.path("code").asText()).isEqualTo("AFTERSALE_ALREADY_REQUESTED");
        assertThat(ticketCount(paidOrder)).isEqualTo(1);

        String shippedOrder = "SC009-SHIPPED-" + runId;
        when(tradePort.loadOrder(eq(buyerId), eq(shippedOrder)))
                .thenReturn(paidOrderView(shippedOrder, buyerId, "SHIPPED", false, false));
        JsonNode ineligible = postJson("/api/v1/aftersales", buyer,
                applyBody(shippedOrder, "REFUND_ONLY"), 409);
        assertThat(ineligible.path("code").asText()).isEqualTo("AFTERSALE_NOT_ELIGIBLE");

        String holdFailureOrder = "SC009-HOLDFAIL-" + runId;
        when(tradePort.loadOrder(eq(buyerId), eq(holdFailureOrder)))
                .thenReturn(paidOrderView(holdFailureOrder, buyerId, "PAID", true, false));
        when(tradePort.hold(eq(buyerId), eq(holdFailureOrder), anyString(), any(AftersaleType.class)))
                .thenThrow(AftersaleException.conflict("ORDER_AFTERSALE_CONFLICT", "Hold failed"));
        JsonNode holdFailure = postJson("/api/v1/aftersales", buyer,
                applyBody(holdFailureOrder, "REFUND_ONLY"), 409);
        assertThat(holdFailure.path("code").asText()).isEqualTo("ORDER_AFTERSALE_CONFLICT");
        assertThat(ticketCount(holdFailureOrder)).as("failed hold rolls back the ticket").isZero();
    }

    @Test
    void adminApproveAndRejectAreIdempotentAndRejectReleasesHold() throws Exception {
        String runId = UUID.randomUUID().toString();
        String buyer = token("rv-buyer-" + runId, "BUYER");
        String admin = token("rv-admin-" + runId, "ADMIN");
        long buyerId = userId(buyer);

        String refundOrder = "SC009-APPROVE-" + runId;
        String refundTicket = createRefundTicket(buyer, buyerId, refundOrder);

        JsonNode buyerApprove = postJson("/api/v1/admin/aftersales/" + refundTicket + "/approve",
                buyer, "{\"note\":\"ok\"}", 403);
        assertThat(buyerApprove.path("code").asText()).isEqualTo("FORBIDDEN");

        JsonNode approved = postJson("/api/v1/admin/aftersales/" + refundTicket + "/approve",
                admin, "{\"note\":\"ok\"}", 200);
        assertThat(approved.path("status").asText()).isEqualTo("REFUND_PENDING");
        JsonNode approvedAgain = postJson("/api/v1/admin/aftersales/" + refundTicket + "/approve",
                admin, null, 200);
        assertThat(approvedAgain.path("status").asText()).isEqualTo("REFUND_PENDING");
        assertThat(ticketStatus(refundTicket)).isEqualTo("REFUND_PENDING");

        String rejectOrder = "SC009-REJECT-" + runId;
        String rejectTicket = createRefundTicket(buyer, buyerId, rejectOrder);
        when(tradePort.release(eq(rejectOrder), eq(rejectTicket)))
                .thenReturn(new AftersaleRelease(false));
        JsonNode rejected = postJson("/api/v1/admin/aftersales/" + rejectTicket + "/reject",
                admin, "{\"note\":\"不符合条件\"}", 200);
        assertThat(rejected.path("status").asText()).isEqualTo("REJECTED");
        verify(tradePort, times(1)).release(rejectOrder, rejectTicket);
        postJson("/api/v1/admin/aftersales/" + rejectTicket + "/reject", admin, null, 200);
        verify(tradePort, times(1)).release(rejectOrder, rejectTicket);

        String rollbackOrder = "SC009-REJECTFAIL-" + runId;
        String rollbackTicket = createRefundTicket(buyer, buyerId, rollbackOrder);
        when(tradePort.release(eq(rollbackOrder), eq(rollbackTicket)))
                .thenThrow(AftersaleException.conflict("AFTERSALE_RELEASE_FAILED", "Release failed"));
        JsonNode releaseFailure = postJson("/api/v1/admin/aftersales/" + rollbackTicket + "/reject",
                admin, null, 409);
        assertThat(releaseFailure.path("code").asText()).isEqualTo("AFTERSALE_RELEASE_FAILED");
        assertThat(ticketStatus(rollbackTicket))
                .as("failed release keeps the ticket in REQUESTED").isEqualTo("REQUESTED");
    }

    @Test
    void returnFlowRequiresShipmentAndRestocksOnlyOnce() throws Exception {
        String runId = UUID.randomUUID().toString();
        String buyer = token("ret-buyer-" + runId, "BUYER");
        String admin = token("ret-admin-" + runId, "ADMIN");
        long buyerId = userId(buyer);

        String orderNo = "SC009-RETURN-" + runId;
        when(tradePort.loadOrder(eq(buyerId), eq(orderNo)))
                .thenReturn(completedOrderView(orderNo, buyerId));
        when(tradePort.hold(eq(buyerId), eq(orderNo), anyString(), eq(AftersaleType.RETURN_AND_REFUND)))
                .thenAnswer(invocation -> new AftersaleHold(orderNo, invocation.getArgument(2), "COMPLETED",
                        2000L, "CNY", "PAY-2", false));
        String aftersaleNo = postJson("/api/v1/aftersales", buyer,
                applyBody(orderNo, "RETURN_AND_REFUND"), 201).path("aftersaleNo").asText();

        JsonNode approved = postJson("/api/v1/admin/aftersales/" + aftersaleNo + "/approve",
                admin, null, 200);
        assertThat(approved.path("status").asText()).isEqualTo("RETURN_PENDING");

        JsonNode earlyAcceptance = postJson("/api/v1/admin/aftersales/" + aftersaleNo + "/return-acceptance",
                admin, null, 409);
        assertThat(earlyAcceptance.path("code").asText()).isEqualTo("RETURN_NOT_SUBMITTED");
        verify(tradePort, never()).restockForReturnAcceptance(anyString(), anyString());

        JsonNode shipment = postJson("/api/v1/aftersales/" + aftersaleNo + "/return-shipment",
                buyer, "{\"carrier\":\"SF\",\"trackingNo\":\"RT1001\"}", 200);
        assertThat(shipment.path("returnShipment").path("carrier").asText()).isEqualTo("SF");
        String submittedAt = shipment.path("returnShipment").path("submittedAt").asText();

        JsonNode retriedShipment = postJson("/api/v1/aftersales/" + aftersaleNo + "/return-shipment",
                buyer, "{\"carrier\":\"SF\",\"trackingNo\":\"RT1001\"}", 200);
        assertThat(retriedShipment.path("returnShipment").path("submittedAt").asText())
                .isEqualTo(submittedAt);
        JsonNode shipmentConflict = postJson("/api/v1/aftersales/" + aftersaleNo + "/return-shipment",
                buyer, "{\"carrier\":\"YTO\",\"trackingNo\":\"RT2002\"}", 409);
        assertThat(shipmentConflict.path("code").asText()).isEqualTo("RETURN_SHIPMENT_CONFLICT");

        when(tradePort.restockForReturnAcceptance(eq(orderNo), eq(aftersaleNo)))
                .thenReturn(new AftersaleRestock(true));
        JsonNode accepted = postJson("/api/v1/admin/aftersales/" + aftersaleNo + "/return-acceptance",
                admin, "{\"note\":\"验收通过\"}", 200);
        assertThat(accepted.path("status").asText()).isEqualTo("REFUND_PENDING");
        assertThat(accepted.path("acceptedAt").isNull()).isFalse();
        verify(tradePort, times(1)).restockForReturnAcceptance(orderNo, aftersaleNo);
        postJson("/api/v1/admin/aftersales/" + aftersaleNo + "/return-acceptance", admin, null, 200);
        verify(tradePort, times(1)).restockForReturnAcceptance(orderNo, aftersaleNo);
        assertThat(acceptanceCount(aftersaleNo)).isEqualTo(1);

        String failureOrder = "SC009-RESTOCKFAIL-" + runId;
        when(tradePort.loadOrder(eq(buyerId), eq(failureOrder)))
                .thenReturn(completedOrderView(failureOrder, buyerId));
        when(tradePort.hold(eq(buyerId), eq(failureOrder), anyString(), eq(AftersaleType.RETURN_AND_REFUND)))
                .thenAnswer(invocation -> new AftersaleHold(failureOrder, invocation.getArgument(2),
                        "COMPLETED", 2000L, "CNY", "PAY-3", false));
        String failingTicket = postJson("/api/v1/aftersales", buyer,
                applyBody(failureOrder, "RETURN_AND_REFUND"), 201).path("aftersaleNo").asText();
        postJson("/api/v1/admin/aftersales/" + failingTicket + "/approve", admin, null, 200);
        postJson("/api/v1/aftersales/" + failingTicket + "/return-shipment", buyer,
                "{\"carrier\":\"SF\",\"trackingNo\":\"RT3003\"}", 200);
        when(tradePort.restockForReturnAcceptance(eq(failureOrder), eq(failingTicket)))
                .thenThrow(AftersaleException.conflict("INVENTORY_STATE_CONFLICT", "Restock failed"));
        JsonNode restockFailure = postJson("/api/v1/admin/aftersales/" + failingTicket
                + "/return-acceptance", admin, null, 409);
        assertThat(restockFailure.path("code").asText()).isEqualTo("INVENTORY_STATE_CONFLICT");
        assertThat(ticketStatus(failingTicket))
                .as("failed restock keeps the ticket in RETURN_PENDING").isEqualTo("RETURN_PENDING");
        assertThat(acceptanceCount(failingTicket)).isZero();
    }

    @Test
    void mockRefundKeepsPendingOnFailureAndCanBeRetried() throws Exception {
        String runId = UUID.randomUUID().toString();
        String buyer = token("ref-buyer-" + runId, "BUYER");
        String admin = token("ref-admin-" + runId, "ADMIN");
        long buyerId = userId(buyer);

        String orderNo = "SC009-REFUND-" + runId;
        String aftersaleNo = createRefundTicket(buyer, buyerId, orderNo);
        postJson("/api/v1/admin/aftersales/" + aftersaleNo + "/approve", admin, null, 200);

        JsonNode buyerRefund = postJson("/api/v1/dev/aftersales/" + aftersaleNo + "/mock-refund",
                buyer, "{\"simulateFailure\":true}", 403);
        assertThat(buyerRefund.path("code").asText()).isEqualTo("FORBIDDEN");

        when(tradePort.executeMockRefund(eq(orderNo), eq(aftersaleNo), eq(true), any()))
                .thenReturn(new RefundOutcome("RF-1", 1490L, "CNY", "FAILED",
                        false, false, "渠道超时", null));
        JsonNode failed = postJson("/api/v1/dev/aftersales/" + aftersaleNo + "/mock-refund",
                admin, "{\"simulateFailure\":true,\"failureReason\":\"渠道超时\"}", 200);
        assertThat(failed.path("status").asText()).isEqualTo("REFUND_PENDING");
        assertThat(failed.path("refundFailureReason").asText()).isEqualTo("渠道超时");
        assertThat(failed.path("refundNo").asText()).isEqualTo("RF-1");

        when(tradePort.executeMockRefund(eq(orderNo), eq(aftersaleNo), eq(false), any()))
                .thenReturn(new RefundOutcome("RF-1", 1490L, "CNY", "SUCCEEDED",
                        true, true, null, Instant.now()));
        JsonNode refunded = postJson("/api/v1/dev/aftersales/" + aftersaleNo + "/mock-refund",
                admin, null, 200);
        assertThat(refunded.path("status").asText()).isEqualTo("REFUNDED");
        assertThat(refunded.path("refundNo").asText()).isEqualTo("RF-1");
        assertThat(refunded.path("refundFailureReason").isNull()).isTrue();
        assertThat(refunded.path("refundedAt").isNull()).isFalse();

        JsonNode idempotent = postJson("/api/v1/dev/aftersales/" + aftersaleNo + "/mock-refund",
                admin, null, 200);
        assertThat(idempotent.path("status").asText()).isEqualTo("REFUNDED");
        verify(tradePort, times(1)).executeMockRefund(eq(orderNo), eq(aftersaleNo), eq(false), any());

        String pendingOrder = "SC009-PENDING-" + runId;
        String pendingTicket = createRefundTicket(buyer, buyerId, pendingOrder);
        JsonNode notApproved = postJson("/api/v1/dev/aftersales/" + pendingTicket + "/mock-refund",
                admin, null, 409);
        assertThat(notApproved.path("code").asText()).isEqualTo("AFTERSALE_STATE_CONFLICT");
    }

    @Test
    void reviewsRequireCompletedOwnedOrderAndExposeNoPrivateFields() throws Exception {
        String runId = UUID.randomUUID().toString();
        String buyer = token("rev-buyer-" + runId, "BUYER");
        String other = token("rev-other-" + runId, "BUYER");
        long buyerId = userId(buyer);
        long otherId = userId(other);

        long productId = insertProduct("review product " + runId);
        long skuId = insertSku(productId, "RVS-" + runId, "标准装", 990L);
        String orderNo = "SC009-REVIEW-" + runId;
        long orderItemId = System.nanoTime();
        when(orderReviewPort.loadOrder(eq(buyerId), eq(orderNo)))
                .thenReturn(new ReviewableOrder(orderNo, buyerId, "COMPLETED",
                        List.of(new ReviewableItem(orderItemId, skuId, "测试商品", "标准装"))));
        when(orderReviewPort.loadOrder(eq(otherId), eq(orderNo)))
                .thenThrow(ReviewException.forbidden("ORDER_FORBIDDEN", "Access denied to order"));

        postJson("/api/v1/orders/" + orderNo + "/items/" + orderItemId + "/reviews", null,
                reviewBody(5, "很好"), 401);
        JsonNode forbidden = postJson("/api/v1/orders/" + orderNo + "/items/" + orderItemId + "/reviews",
                other, reviewBody(5, "很好"), 403);
        assertThat(forbidden.path("code").asText()).isEqualTo("ORDER_FORBIDDEN");

        String shippedOrder = "SC009-REVIEW-SHIPPED-" + runId;
        when(orderReviewPort.loadOrder(eq(buyerId), eq(shippedOrder)))
                .thenReturn(new ReviewableOrder(shippedOrder, buyerId, "SHIPPED", List.of()));
        JsonNode notCompleted = postJson("/api/v1/orders/" + shippedOrder + "/items/1/reviews",
                buyer, reviewBody(5, "很好"), 409);
        assertThat(notCompleted.path("code").asText()).isEqualTo("ORDER_NOT_COMPLETED");

        JsonNode missingItem = postJson("/api/v1/orders/" + orderNo + "/items/9999/reviews",
                buyer, reviewBody(5, "很好"), 404);
        assertThat(missingItem.path("code").asText()).isEqualTo("ORDER_ITEM_NOT_FOUND");

        JsonNode invalidRating = postJson("/api/v1/orders/" + orderNo + "/items/" + orderItemId + "/reviews",
                buyer, reviewBody(6, "超范围"), 400);
        assertThat(invalidRating.path("code").asText()).isEqualTo("VALIDATION_FAILED");

        JsonNode review = postJson("/api/v1/orders/" + orderNo + "/items/" + orderItemId + "/reviews",
                buyer, reviewBody(5, "很好，物流快"), 201);
        assertThat(review.path("rating").asInt()).isEqualTo(5);
        assertThat(review.path("content").asText()).isEqualTo("很好，物流快");

        JsonNode duplicate = postJson("/api/v1/orders/" + orderNo + "/items/" + orderItemId + "/reviews",
                buyer, reviewBody(4, "重复"), 409);
        assertThat(duplicate.path("code").asText()).isEqualTo("REVIEW_ALREADY_SUBMITTED");
        assertThat(reviewCount(orderItemId)).isEqualTo(1);

        JsonNode page = getJson("/api/v1/products/" + productId + "/reviews", 200);
        assertThat(page.path("items")).hasSize(1);
        JsonNode item = page.path("items").get(0);
        assertThat(item.path("rating").asInt()).isEqualTo(5);
        assertThat(item.path("content").asText()).isEqualTo("很好，物流快");
        assertThat(item.path("skuName").asText()).isEqualTo("标准装");
        List<String> fields = new ArrayList<>();
        item.fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactlyInAnyOrder("reviewId", "skuId", "skuName", "rating", "content",
                "createdAt");
        assertThat(fields).doesNotContain("orderNo", "userId", "receiverPhone", "receiverAddress");
    }

    @Test
    void concurrentApplicationsKeepSingleActiveTicket() throws Exception {
        String runId = UUID.randomUUID().toString();
        String buyer = token("conc-buyer-" + runId, "BUYER");
        long buyerId = userId(buyer);
        String orderNo = "SC009-CONC-" + runId;

        when(tradePort.loadOrder(eq(buyerId), eq(orderNo)))
                .thenReturn(paidOrderView(orderNo, buyerId, "PAID", true, false));
        when(tradePort.hold(eq(buyerId), eq(orderNo), anyString(), eq(AftersaleType.REFUND_ONLY)))
                .thenAnswer(invocation -> new AftersaleHold(orderNo, invocation.getArgument(2), "PAID",
                        1490L, "CNY", "PAY-1", false));

        List<Integer> statuses = applyConcurrently(buyer, orderNo, 4);
        assertThat(statuses.stream().filter(code -> code == 201).count())
                .as("exactly one application wins").isEqualTo(1);
        assertThat(statuses.stream().filter(code -> code == 409).count()).isEqualTo(3);
        assertThat(ticketCount(orderNo)).isEqualTo(1);
    }

    @Test
    void concurrentApproveAndRejectStrictlyResolvesToOneOutcome() throws Exception {
        String runId = UUID.randomUUID().toString();
        String buyer = token("race-rev-buyer-" + runId, "BUYER");
        String admin = token("race-rev-admin-" + runId, "ADMIN");
        long buyerId = userId(buyer);
        String orderNo = "SC009-REV-RACE-" + runId;
        String aftersaleNo = createRefundTicket(buyer, buyerId, orderNo);
        when(tradePort.release(eq(orderNo), eq(aftersaleNo))).thenReturn(new AftersaleRelease(false));

        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.concurrent.Future<Integer> approveFuture = pool.submit(() -> {
                start.await();
                return mvc.perform(post("/api/v1/admin/aftersales/" + aftersaleNo + "/approve")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"note\":\"approve\"}"))
                        .andReturn().getResponse().getStatus();
            });
            java.util.concurrent.Future<Integer> rejectFuture = pool.submit(() -> {
                start.await();
                return mvc.perform(post("/api/v1/admin/aftersales/" + aftersaleNo + "/reject")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"note\":\"reject\"}"))
                        .andReturn().getResponse().getStatus();
            });
            start.countDown();
            int approveStatus = approveFuture.get(15, java.util.concurrent.TimeUnit.SECONDS);
            int rejectStatus = rejectFuture.get(15, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(List.of(approveStatus, rejectStatus)).containsExactlyInAnyOrder(200, 409);
            assertThat(ticketStatus(aftersaleNo)).isIn("REFUND_PENDING", "REJECTED");
        } finally {
            pool.shutdownNow();
        }
    }

    private List<Integer> applyConcurrently(String token, String orderNo, int attempts) throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(attempts);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            List<java.util.concurrent.Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return mvc.perform(post("/api/v1/aftersales")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(applyBody(orderNo, "REFUND_ONLY")))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (java.util.concurrent.Future<Integer> future : futures) {
                statuses.add(future.get(30, java.util.concurrent.TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private String createRefundTicket(String buyer, long buyerId, String orderNo) throws Exception {
        when(tradePort.loadOrder(eq(buyerId), eq(orderNo)))
                .thenReturn(paidOrderView(orderNo, buyerId, "PAID", true, false));
        when(tradePort.hold(eq(buyerId), eq(orderNo), anyString(), eq(AftersaleType.REFUND_ONLY)))
                .thenAnswer(invocation -> new AftersaleHold(orderNo, invocation.getArgument(2), "PAID",
                        1490L, "CNY", "PAY-1", false));
        return postJson("/api/v1/aftersales", buyer, applyBody(orderNo, "REFUND_ONLY"), 201)
                .path("aftersaleNo").asText();
    }

    private static AftersaleOrderView paidOrderView(String orderNo, long userId, String status,
                                                    boolean refundOnly, boolean returnAndRefund) {
        return new AftersaleOrderView(orderNo, userId, status, "NONE", null, 1490L, 0L, "CNY",
                "PAY-1", Instant.now(), null, refundOnly, returnAndRefund, List.of());
    }

    private static AftersaleOrderView completedOrderView(String orderNo, long userId) {
        return new AftersaleOrderView(orderNo, userId, "COMPLETED", "NONE", null, 2000L, 0L, "CNY",
                "PAY-2", Instant.now(), Instant.now(), false, true,
                List.of(new com.shangcheng.mall.aftersale.port.AftersaleItemView(
                        9001L, 5001L, "测试商品", "标准装", 1000L, 2, 2000L)));
    }

    private static String applyBody(String orderNo, String type) {
        return """
                {"orderNo":"%s","type":"%s","reason":"不想要了"}
                """.formatted(orderNo, type);
    }

    private static String reviewBody(int rating, String content) {
        return """
                {"rating":%d,"content":"%s"}
                """.formatted(rating, content);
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

    private JsonNode getJson(String path, int statusCode) throws Exception {
        return body(mvc.perform(get(path)).andExpect(status().is(statusCode)).andReturn());
    }

    private JsonNode body(MvcResult result) throws Exception {
        String content = result.getResponse().getContentAsString();
        return content.isBlank() ? json.createObjectNode() : json.readTree(content);
    }

    private int ticketCount(String orderNo) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM aftersale_ticket WHERE order_no = ?",
                Integer.class, orderNo);
    }

    private String ticketStatus(String aftersaleNo) {
        return jdbc.queryForObject("SELECT status FROM aftersale_ticket WHERE aftersale_no = ?",
                String.class, aftersaleNo);
    }

    private int acceptanceCount(String aftersaleNo) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM aftersale_return_acceptance WHERE aftersale_no = ?",
                Integer.class, aftersaleNo);
    }

    private int reviewCount(long orderItemId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM order_item_review WHERE order_item_id = ?",
                Integer.class, orderItemId);
    }

    private long insertProduct(String name) {
        jdbc.update("""
                INSERT INTO product (name, description, status, created_at, updated_at)
                VALUES (?, NULL, 'ON_SALE', NOW(3), NOW(3))
                """, name);
        return jdbc.queryForObject("SELECT id FROM product WHERE name = ?", Long.class, name);
    }

    private long insertSku(long productId, String skuCode, String skuName, long priceFen) {
        jdbc.update("""
                INSERT INTO product_sku (product_id, sku_code, sku_name, price_fen, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'ON_SALE', NOW(3), NOW(3))
                """, productId, skuCode, skuName, priceFen);
        return jdbc.queryForObject("SELECT id FROM product_sku WHERE sku_code = ?", Long.class, skuCode);
    }
}
