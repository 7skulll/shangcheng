package com.shangcheng.mall.reconciliation;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.cart.service.RedisCartService;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.messaging.mapper.OutboxEventMapper;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.RefundStatus;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelRefundOutcome;
import com.shangcheng.mall.payment.channel.TestPaymentChannel;
import com.shangcheng.mall.payment.domain.PaymentRecordEntity;
import com.shangcheng.mall.payment.domain.PaymentStatus;
import com.shangcheng.mall.payment.domain.RefundRecordEntity;
import com.shangcheng.mall.payment.domain.RefundRecordStatus;
import com.shangcheng.mall.payment.mapper.PaymentRecordMapper;
import com.shangcheng.mall.payment.mapper.RefundRecordMapper;
import com.shangcheng.mall.payment.service.PaymentOrchestrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
class PaymentReconciliationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TestPaymentChannel testChannel;

    @Autowired
    private PaymentOrchestrationService paymentOrchestrationService;

    @Autowired
    private InventoryApplicationService inventoryService;

    @Autowired
    private RedisCartService redisCartService;

    @Autowired
    private TradeOrderMapper orderMapper;

    @Autowired
    private PaymentRecordMapper paymentRecordMapper;

    @Autowired
    private RefundRecordMapper refundRecordMapper;

    @Autowired
    private OutboxEventMapper outboxEventMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        testChannel.reset();
        jdbcTemplate.execute("DELETE FROM reconciliation_discrepancy_action");
        jdbcTemplate.execute("DELETE FROM reconciliation_discrepancy");
        jdbcTemplate.execute("DELETE FROM reconciliation_batch");
        jdbcTemplate.execute("DELETE FROM refund_record WHERE channel = 'TEST_PAY'");
        jdbcTemplate.execute("DELETE FROM payment_record WHERE channel = 'TEST_PAY'");
    }

    @Test
    void missedPaymentCallbackReconcilesIdempotentlyAndCompensatesViaTradeService() throws Exception {
        String adminToken = obtainToken("recon-admin-" + shortId(), "ADMIN");
        String buyerToken = obtainToken("recon-buyer-" + shortId(), "BUYER");
        long skuId = createPublishedSkuWithInventory(adminToken, 12000L, 10);

        String orderNo = placeOrder(buyerToken, skuId, 1);
        JsonNode payRes = initiatePayment(buyerToken, orderNo);
        String paymentNo = payRes.get("paymentNo").asText();
        String channelTradeNo = payRes.get("channelTradeNo").asText();
        LocalDate billDate = LocalDate.of(2026, 12, 10);
        Instant paidAt = Instant.parse("2026-12-10T06:00:00Z");

        // Buyer cannot access reconciliation admin API
        mockMvc.perform(get("/api/v1/admin/reconciliation/batches")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isForbidden());

        // Import CSV bill where channel shows SUCCEEDED while local is still PENDING (missed callback)
        String csv = "bizType,localBizNo,channelTradeNo,orderNo,amount,currency,channelStatus,occurredAt\n"
                + "PAYMENT," + paymentNo + "," + channelTradeNo + "," + orderNo + ",12000,CNY,SUCCEEDED," + paidAt + "\n";

        JsonNode batch1 = importCsvBill(adminToken, TestPaymentChannel.CHANNEL_CODE,
                TestPaymentChannel.MERCHANT_ID, billDate, "CNY", 30, csv);
        String batchNo = batch1.get("batchNo").asText();
        assertThat(batch1.get("totalBillRecords").asInt()).isEqualTo(1);
        assertThat(batch1.get("matchedCount").asInt()).isEqualTo(0);
        assertThat(batch1.get("discrepancyCount").asInt()).isEqualTo(1);
        assertThat(batch1.get("runCount").asInt()).isEqualTo(1);

        // Re-importing the exact same CSV bill must be idempotent with zero duplicate discrepancies
        JsonNode batch2 = importCsvBill(adminToken, TestPaymentChannel.CHANNEL_CODE,
                TestPaymentChannel.MERCHANT_ID, billDate, "CNY", 30, csv);
        assertThat(batch2.get("batchNo").asText()).isEqualTo(batchNo);
        assertThat(batch2.get("runCount").asInt()).isEqualTo(2);
        assertThat(batch2.get("discrepancyCount").asInt()).isEqualTo(1);

        JsonNode discs = listDiscrepancies(adminToken, batchNo);
        assertThat(discs).hasSize(1);
        String discrepancyNo = discs.get(0).get("discrepancyNo").asText();
        assertThat(discs.get(0).get("bizType").asText()).isEqualTo("PAYMENT");
        assertThat(discs.get(0).get("discrepancyType").asText()).isEqualTo("STATUS_LAG");
        assertThat(discs.get(0).get("status").asText()).isEqualTo("OPEN");

        // Compensate via unified PaymentTxService
        MvcResult resolveRes = mockMvc.perform(post("/api/v1/admin/reconciliation/discrepancies/{no}/resolve", discrepancyNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action":"COMPENSATE_PAYMENT","note":"Confirmed missed callback from channel bill"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discrepancy.status").value("RESOLVED"))
                .andExpect(jsonPath("$.discrepancy.resolutionAction").value("COMPENSATE_PAYMENT"))
                .andReturn();
        JsonNode resolvedDetail = objectMapper.readTree(resolveRes.getResponse().getContentAsString());
        assertThat(resolvedDetail.get("actions")).hasSize(1);
        assertThat(resolvedDetail.get("actions").get(0).get("outcome").asText()).isEqualTo("SUCCEEDED");

        // Verify local order, payment, inventory, and OrderPaid Outbox
        TradeOrderEntity order = orderMapper.findByOrderNo(orderNo);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID.name());
        PaymentRecordEntity payment = paymentRecordMapper.findByPaymentNo(paymentNo);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED.name());
        var stock = inventoryService.getInventory(skuId).orElseThrow();
        assertThat(stock.availableQty()).isEqualTo(9);
        assertThat(stock.reservedQty()).isEqualTo(0);
        assertThat(outboxEventMapper.findByEventId("order-paid-" + orderNo)).isNotNull();

        // Re-running the same bill now shows 1 matched and 0 open discrepancies
        JsonNode batch3 = importCsvBill(adminToken, TestPaymentChannel.CHANNEL_CODE,
                TestPaymentChannel.MERCHANT_ID, billDate, "CNY", 30, csv);
        assertThat(batch3.get("matchedCount").asInt()).isEqualTo(1);
        assertThat(batch3.get("discrepancyCount").asInt()).isEqualTo(0);
    }

    @Test
    void refundAndPaymentReconcileSeparatelyAndCompensateLaggingRefund() throws Exception {
        String adminToken = obtainToken("recon-rfd-admin-" + shortId(), "ADMIN");
        String buyerToken = obtainToken("recon-rfd-buyer-" + shortId(), "BUYER");
        long skuId = createPublishedSkuWithInventory(adminToken, 8500L, 10);

        String orderNo = placeOrder(buyerToken, skuId, 1);
        JsonNode payRes = initiatePayment(buyerToken, orderNo);
        String paymentNo = payRes.get("paymentNo").asText();
        String channelTradeNo = payRes.get("channelTradeNo").asText();
        testChannel.simulateBuyerPaid(paymentNo);
        mockMvc.perform(get("/api/v1/orders/{orderNo}/payment", orderNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"));

        // Apply and approve aftersale, then force channel refund to PROCESSING (local VERIFYING)
        String aftersaleNo = applyAndApproveRefundOnly(buyerToken, adminToken, orderNo);
        testChannel.forceNextRefundOutcome(aftersaleNo, ChannelRefundOutcome.PROCESSING);
        var refundExec = paymentOrchestrationService.executeChannelRefund(orderNo, aftersaleNo);
        assertThat(refundExec.recordStatus()).isEqualTo(RefundRecordStatus.VERIFYING);
        String refundNo = refundExec.refundNo();
        RefundRecordEntity localRefund = refundRecordMapper.findByRefundNo(refundNo);
        String channelRefundNo = localRefund.getChannelRefundNo();

        // Before compensation, inventory is still 9 (not restocked yet)
        assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(9);

        LocalDate billDate = LocalDate.of(2026, 12, 11);
        Instant occurredAt = Instant.parse("2026-12-11T08:00:00Z");
        String csv = "bizType,localBizNo,channelTradeNo,orderNo,amount,currency,channelStatus,occurredAt\n"
                + "PAYMENT," + paymentNo + "," + channelTradeNo + "," + orderNo + ",8500,CNY,SUCCEEDED," + occurredAt + "\n"
                + "REFUND," + refundNo + "," + channelRefundNo + "," + orderNo + ",8500,CNY,SUCCEEDED," + occurredAt + "\n";

        JsonNode batch = importCsvBill(adminToken, TestPaymentChannel.CHANNEL_CODE,
                TestPaymentChannel.MERCHANT_ID, billDate, "CNY", 30, csv);
        assertThat(batch.get("totalBillRecords").asInt()).isEqualTo(2);
        assertThat(batch.get("matchedCount").asInt()).isEqualTo(1);
        assertThat(batch.get("discrepancyCount").asInt()).isEqualTo(1);

        JsonNode discs = listDiscrepancies(adminToken, batch.get("batchNo").asText());
        assertThat(discs).hasSize(1);
        String discNo = discs.get(0).get("discrepancyNo").asText();
        assertThat(discs.get(0).get("bizType").asText()).isEqualTo("REFUND");
        assertThat(discs.get(0).get("discrepancyType").asText()).isEqualTo("STATUS_LAG");

        // Compensate refund through unified PaymentTxService
        mockMvc.perform(post("/api/v1/admin/reconciliation/discrepancies/{no}/resolve", discNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action":"COMPENSATE_REFUND","note":"Channel bill confirms refund succeeded"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discrepancy.status").value("RESOLVED"))
                .andExpect(jsonPath("$.discrepancy.resolutionAction").value("COMPENSATE_REFUND"));

        assertThat(refundRecordMapper.findByRefundNo(refundNo).getStatus()).isEqualTo(RefundRecordStatus.SUCCEEDED.name());
        assertThat(orderMapper.findByOrderNo(orderNo).getRefundStatus()).isEqualTo(RefundStatus.REFUNDED.name());
        assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(10);
        assertThat(outboxEventMapper.findByEventId("order-refunded-" + aftersaleNo)).isNotNull();

        // Aftersale ticket is also synced to REFUNDED
        mockMvc.perform(get("/api/v1/aftersales/{no}", aftersaleNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));
    }

    @Test
    void classifiesAllDiscrepanciesAndBlocksAutoCompensationOnAmbiguousCases() throws Exception {
        String adminToken = obtainToken("recon-all-admin-" + shortId(), "ADMIN");
        String buyerToken = obtainToken("recon-all-buyer-" + shortId(), "BUYER");
        long skuId = createPublishedSkuWithInventory(adminToken, 5000L, 20);
        LocalDate billDate = LocalDate.of(2026, 12, 12);
        LocalDateTime midday = LocalDateTime.of(2026, 12, 12, 12, 0, 0);

        // Order A: paid locally at midday, omitted from bill -> CHANNEL_MISSING
        String orderMissingInChannel = placeOrder(buyerToken, skuId, 1);
        JsonNode payA = initiatePayment(buyerToken, orderMissingInChannel);
        String payNoA = payA.get("paymentNo").asText();
        testChannel.simulateBuyerPaid(payNoA);
        mockMvc.perform(get("/api/v1/orders/{orderNo}/payment", orderMissingInChannel)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isOk());
        setPaymentPaidAt(payNoA, midday);

        // Order B: PENDING locally, bill has wrong amount (4900 vs 5000) -> AMOUNT_MISMATCH
        String orderAmtMismatch = placeOrder(buyerToken, skuId, 1);
        JsonNode payB = initiatePayment(buyerToken, orderAmtMismatch);
        String payNoB = payB.get("paymentNo").asText();
        String chTradeB = payB.get("channelTradeNo").asText();

        // Order C: PENDING locally, duplicated twice in bill -> DUPLICATE_BILL_RECORD
        String orderDup = placeOrder(buyerToken, skuId, 1);
        JsonNode payC = initiatePayment(buyerToken, orderDup);
        String payNoC = payC.get("paymentNo").asText();
        String chTradeC = payC.get("channelTradeNo").asText();

        // Order D: PENDING locally, bill has conflicting channelTradeNo -> UNMATCHED_AMBIGUOUS
        String orderAmbiguous = placeOrder(buyerToken, skuId, 1);
        JsonNode payD = initiatePayment(buyerToken, orderAmbiguous);
        String payNoD = payD.get("paymentNo").asText();

        Instant t = Instant.parse("2026-12-12T12:15:00Z");
        String csv = "bizType,localBizNo,channelTradeNo,orderNo,amount,currency,channelStatus,occurredAt\n"
                + "PAYMENT," + payNoB + "," + chTradeB + "," + orderAmtMismatch + ",4900,CNY,SUCCEEDED," + t + "\n"
                + "PAYMENT," + payNoC + "," + chTradeC + "," + orderDup + ",5000,CNY,SUCCEEDED," + t + "\n"
                + "PAYMENT," + payNoC + "," + chTradeC + "," + orderDup + ",5000,CNY,SUCCEEDED," + t + "\n"
                + "PAYMENT," + payNoD + ",CH_CONFLICT_" + shortId() + "," + orderAmbiguous + ",5000,CNY,SUCCEEDED," + t + "\n"
                + "PAYMENT,PAY_UNKNOWN_" + shortId() + ",CH_UNKNOWN_" + shortId() + ",ORD_UNKNOWN,5000,CNY,SUCCEEDED," + t + "\n";

        JsonNode batch = importCsvBill(adminToken, TestPaymentChannel.CHANNEL_CODE,
                TestPaymentChannel.MERCHANT_ID, billDate, "CNY", 30, csv);
        String batchNo = batch.get("batchNo").asText();
        JsonNode discs = listDiscrepancies(adminToken, batchNo);

        Map<String, String> discNoByType = new java.util.HashMap<>();
        for (JsonNode d : discs) {
            discNoByType.put(d.get("discrepancyType").asText(), d.get("discrepancyNo").asText());
        }
        assertThat(discNoByType.keySet()).containsExactlyInAnyOrder(
                "CHANNEL_MISSING", "AMOUNT_MISMATCH", "DUPLICATE_BILL_RECORD", "UNMATCHED_AMBIGUOUS", "LOCAL_MISSING");

        // Every non-STATUS_LAG discrepancy MUST reject COMPENSATE_PAYMENT and never mutate local trade state
        for (String type : List.of("AMOUNT_MISMATCH", "DUPLICATE_BILL_RECORD", "UNMATCHED_AMBIGUOUS", "LOCAL_MISSING", "CHANNEL_MISSING")) {
            String discNo = discNoByType.get(type);
            mockMvc.perform(post("/api/v1/admin/reconciliation/discrepancies/{no}/resolve", discNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"action":"COMPENSATE_PAYMENT","note":"Attempt auto compensate"}
                                    """))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("RECONCILIATION_AUTO_COMPENSATE_FORBIDDEN"));

            // Verify rejected attempt was audited
            mockMvc.perform(get("/api/v1/admin/reconciliation/discrepancies/{no}", discNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.discrepancy.status").value("OPEN"))
                    .andExpect(jsonPath("$.actions[0].outcome").value("REJECTED"));
        }

        // Local PENDING orders B, C, D remain PENDING_PAYMENT
        assertThat(orderMapper.findByOrderNo(orderAmtMismatch).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT.name());
        assertThat(orderMapper.findByOrderNo(orderDup).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT.name());
        assertThat(orderMapper.findByOrderNo(orderAmbiguous).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT.name());

        // Manual resolution requires a non-blank note and records audit trail
        String amtDiscNo = discNoByType.get("AMOUNT_MISMATCH");
        mockMvc.perform(post("/api/v1/admin/reconciliation/discrepancies/{no}/resolve", amtDiscNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action":"MANUAL_RESOLVE","note":"Verified fee deduction offline with finance"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discrepancy.status").value("RESOLVED"))
                .andExpect(jsonPath("$.discrepancy.resolutionAction").value("MANUAL_RESOLVE"))
                .andExpect(jsonPath("$.actions.length()").value(2));
    }

    @Test
    void crossDayGraceWindowAvoidsFalseChannelMissingAndMatchesNextDayBill() throws Exception {
        String adminToken = obtainToken("recon-xday-admin-" + shortId(), "ADMIN");
        String buyerToken = obtainToken("recon-xday-buyer-" + shortId(), "BUYER");
        long skuId = createPublishedSkuWithInventory(adminToken, 6000L, 10);

        String orderNo = placeOrder(buyerToken, skuId, 1);
        JsonNode payRes = initiatePayment(buyerToken, orderNo);
        String paymentNo = payRes.get("paymentNo").asText();
        String channelTradeNo = payRes.get("channelTradeNo").asText();
        testChannel.simulateBuyerPaid(paymentNo);
        mockMvc.perform(get("/api/v1/orders/{orderNo}/payment", orderNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isOk());

        // Paid locally at 2026-12-15 23:55:00 UTC (inside 30-min cross-day grace window)
        setPaymentPaidAt(paymentNo, LocalDateTime.of(2026, 12, 15, 23, 55, 0));

        // Day 2026-12-15 bill is empty -> must NOT false-alarm CHANNEL_MISSING because it is in boundary grace zone
        JsonNode day1Batch = importCsvBill(adminToken, TestPaymentChannel.CHANNEL_CODE,
                TestPaymentChannel.MERCHANT_ID, LocalDate.of(2026, 12, 15), "CNY", 30, "");
        assertThat(day1Batch.get("discrepancyCount").asInt()).isEqualTo(0);

        // Day 2026-12-16 bill contains this payment settled at 00:02:00 UTC -> matches cleanly!
        String nextDayCsv = "bizType,localBizNo,channelTradeNo,orderNo,amount,currency,channelStatus,occurredAt\n"
                + "PAYMENT," + paymentNo + "," + channelTradeNo + "," + orderNo
                + ",6000,CNY,SUCCEEDED,2026-12-16T00:02:00Z\n";
        JsonNode day2Batch = importCsvBill(adminToken, TestPaymentChannel.CHANNEL_CODE,
                TestPaymentChannel.MERCHANT_ID, LocalDate.of(2026, 12, 16), "CNY", 30, nextDayCsv);
        assertThat(day2Batch.get("matchedCount").asInt()).isEqualTo(1);
        assertThat(day2Batch.get("discrepancyCount").asInt()).isEqualTo(0);
    }

    @Test
    void concurrentDiscrepancyResolutionAllowsExactlyOneWinnerAndFetchReturns503WithoutReader() throws Exception {
        String adminToken = obtainToken("recon-conc-admin-" + shortId(), "ADMIN");
        String buyerToken = obtainToken("recon-conc-buyer-" + shortId(), "BUYER");
        long skuId = createPublishedSkuWithInventory(adminToken, 7000L, 10);

        // Verify fetch endpoint fails cleanly with 503 when no ChannelBillReaderPort is registered for a channel
        mockMvc.perform(post("/api/v1/admin/reconciliation/batches/fetch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "channel": "UNREGISTERED_PAY",
                                  "merchantId": "MCH_TEST_001",
                                  "billDate": "2026-12-17",
                                  "currency": "CNY"
                                }
                                """))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("BILL_READER_UNAVAILABLE"));

        String orderNo = placeOrder(buyerToken, skuId, 1);
        JsonNode payRes = initiatePayment(buyerToken, orderNo);
        String paymentNo = payRes.get("paymentNo").asText();
        String channelTradeNo = payRes.get("channelTradeNo").asText();

        String csv = "bizType,localBizNo,channelTradeNo,orderNo,amount,currency,channelStatus,occurredAt\n"
                + "PAYMENT," + paymentNo + "," + channelTradeNo + "," + orderNo
                + ",7000,CNY,SUCCEEDED,2026-12-17T09:00:00Z\n";
        JsonNode batch = importCsvBill(adminToken, TestPaymentChannel.CHANNEL_CODE,
                TestPaymentChannel.MERCHANT_ID, LocalDate.of(2026, 12, 17), "CNY", 30, csv);
        String discNo = listDiscrepancies(adminToken, batch.get("batchNo").asText())
                .get(0).get("discrepancyNo").asText();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Integer> f1 = pool.submit(() -> resolveConcurrently(adminToken, discNo, ready, start));
            Future<Integer> f2 = pool.submit(() -> resolveConcurrently(adminToken, discNo, ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Integer> statuses = List.of(f1.get(10, TimeUnit.SECONDS), f2.get(10, TimeUnit.SECONDS));
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }

        assertThat(orderMapper.findByOrderNo(orderNo).getStatus()).isEqualTo(OrderStatus.PAID.name());
        assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(9);
        mockMvc.perform(get("/api/v1/admin/reconciliation/discrepancies/{no}", discNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discrepancy.status").value("RESOLVED"))
                .andExpect(jsonPath("$.actions.length()").value(1));
    }

    private int resolveConcurrently(String adminToken, String discNo,
                                    CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        start.await(5, TimeUnit.SECONDS);
        return mockMvc.perform(post("/api/v1/admin/reconciliation/discrepancies/{no}/resolve", discNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action":"COMPENSATE_PAYMENT","note":"Concurrent resolve"}
                                """))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    private void setPaymentPaidAt(String paymentNo, LocalDateTime paidAtUtc) {
        PaymentRecordEntity p = paymentRecordMapper.findByPaymentNo(paymentNo);
        p.setPaidAt(paidAtUtc);
        paymentRecordMapper.updateById(p);
    }

    private JsonNode importCsvBill(String adminToken,
                                   String channel,
                                   String merchantId,
                                   LocalDate billDate,
                                   String currency,
                                   int graceMinutes,
                                   String csvContent) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "channel", channel,
                "merchantId", merchantId,
                "billDate", billDate.toString(),
                "currency", currency,
                "graceMinutes", graceMinutes,
                "csvContent", csvContent));
        MvcResult res = mockMvc.perform(post("/api/v1/admin/reconciliation/batches/import")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private JsonNode listDiscrepancies(String adminToken, String batchNo) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/admin/reconciliation/discrepancies")
                        .param("batchNo", batchNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private String obtainToken(String username, String role) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/dev/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"role\":\"" + role + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
    }

    private long createPublishedSkuWithInventory(String adminToken, long price, int stock) throws Exception {
        String suffix = shortId();
        String body = """
                {
                  "name": "Recon Test Product %s",
                  "description": "SC-016",
                  "skus": [{"skuCode": "RCN-%s", "skuName": "Default", "priceFen": %d}]
                }
                """.formatted(suffix, suffix, price);
        MvcResult created = mockMvc.perform(post("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode node = objectMapper.readTree(created.getResponse().getContentAsString());
        long productId = node.get("productId").asLong();
        long skuId = node.get("skus").get(0).get("skuId").asLong();
        mockMvc.perform(post("/api/v1/admin/products/{id}/publish", productId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/dev/inventory/{skuId}/init", skuId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"availableQty\":" + stock + "}"))
                .andExpect(status().isOk());
        return skuId;
    }

    private String placeOrder(String buyerToken, long skuId, int quantity) throws Exception {
        MvcResult cartRes = mockMvc.perform(post("/api/v1/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":" + skuId + ",\"quantity\":" + quantity + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        long cartVersion = objectMapper.readTree(cartRes.getResponse().getContentAsString()).get("version").asLong();
        MvcResult orderRes = mockMvc.perform(post("/api/v1/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                        .header("Idempotency-Key", "idem-" + shortId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items":[{"skuId":%d,"quantity":%d,"cartVersion":%d}]}
                                """.formatted(skuId, quantity, cartVersion)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(orderRes.getResponse().getContentAsString()).get("orderNo").asText();
    }

    private JsonNode initiatePayment(String buyerToken, String orderNo) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/orders/{orderNo}/payments", orderNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private String applyAndApproveRefundOnly(String buyerToken, String adminToken, String orderNo) throws Exception {
        MvcResult applyRes = mockMvc.perform(post("/api/v1/aftersales")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderNo":"%s","type":"REFUND_ONLY","reason":"SC-016 refund recon test"}
                                """.formatted(orderNo)))
                .andExpect(status().isCreated())
                .andReturn();
        String aftersaleNo = objectMapper.readTree(applyRes.getResponse().getContentAsString())
                .get("aftersaleNo").asText();
        mockMvc.perform(post("/api/v1/admin/aftersales/{no}/approve", aftersaleNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Approved for SC-016\"}"))
                .andExpect(status().isOk());
        return aftersaleNo;
    }

    private static String shortId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }
}
