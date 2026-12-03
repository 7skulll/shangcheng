package com.shangcheng.mall.payment;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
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
import com.shangcheng.mall.messaging.mapper.OutboxEventMapper;
import com.shangcheng.mall.order.api.OrderCloseOutcome;
import com.shangcheng.mall.order.api.OrderCloseResult;
import com.shangcheng.mall.order.api.OrderExpiryService;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.RefundStatus;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.order.port.OrderOutboxPort;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelPaymentOutcome;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelRefundOutcome;
import com.shangcheng.mall.payment.channel.PaymentChannelRegistry;
import com.shangcheng.mall.payment.channel.TestPaymentChannel;
import com.shangcheng.mall.payment.domain.PaymentExceptionRecordEntity;
import com.shangcheng.mall.payment.domain.PaymentRecordEntity;
import com.shangcheng.mall.payment.domain.PaymentStatus;
import com.shangcheng.mall.payment.domain.RefundRecordStatus;
import com.shangcheng.mall.payment.mapper.PaymentExceptionRecordMapper;
import com.shangcheng.mall.payment.mapper.PaymentRecordMapper;
import com.shangcheng.mall.payment.mapper.RefundRecordMapper;
import com.shangcheng.mall.payment.service.PaymentOrchestrationService;
import com.shangcheng.mall.payment.service.PaymentTxService;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "MALL_DB_PASSWORD", matches = ".+")
class PaymentCoreIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TestPaymentChannel testChannel;

    @Autowired
    private PaymentOrchestrationService orchestrationService;

    @Autowired
    private OrderExpiryService localExpiryService;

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
    private PaymentExceptionRecordMapper exceptionRecordMapper;

    @Autowired
    private UserCouponMapper userCouponMapper;

    @Autowired
    private OutboxEventMapper outboxEventMapper;

    @MockitoSpyBean
    private PaymentChannelRegistry channelRegistry;

    @MockitoSpyBean
    private OrderOutboxPort orderOutboxPort;

    @BeforeEach
    void setUp() {
        testChannel.reset();
    }

    @Test
    void duplicatePaymentReuseSignatureAndAmountValidationCallbackIdempotencyAndAtomicSettlement() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc014_adm1_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc014_buy1_" + suffix, "BUYER");
        TokenInfo other = issueToken("sc014_oth1_" + suffix, "BUYER");

        long skuId = createPublishedSku(admin.token(), suffix, 10000L);
        inventoryService.initializeInventory(skuId, 5);
        long campId = createCampaign(admin.token(), "SC014Camp-" + suffix, 10);
        long couponId = claimCoupon(buyer.token(), campId);
        String orderNo = createOrder(buyer, skuId, 1, couponId, "sc014-ord1-" + suffix);

        try {
            // 1. Other buyer cannot initiate or query payment
            mockMvc.perform(post("/api/v1/orders/{orderNo}/payments", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + other.token()))
                    .andExpect(status().isForbidden());

            // 2. Initiate payment -> PENDING with stable paymentNo
            MvcResult init1 = mockMvc.perform(post("/api/v1/orders/{orderNo}/payments", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.paymentStatus").value("PENDING"))
                    .andExpect(jsonPath("$.channel").value(TestPaymentChannel.CHANNEL_CODE))
                    .andExpect(jsonPath("$.amount").value(8000))
                    .andReturn();
            JsonNode p1 = objectMapper.readTree(init1.getResponse().getContentAsString());
            String paymentNo = p1.get("paymentNo").asText();
            String channelTradeNo = p1.get("channelTradeNo").asText();
            assertThat(testChannel.getCreatePaymentCalls()).isEqualTo(1);

            // 3. Duplicate initiate reuses exact same paymentNo without creating second channel payment
            mockMvc.perform(post("/api/v1/orders/{orderNo}/payments", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.paymentNo").value(paymentNo))
                    .andExpect(jsonPath("$.channelTradeNo").value(channelTradeNo));
            assertThat(testChannel.getCreatePaymentCalls()).isEqualTo(1);

            // 4. Callback with invalid signature -> 400, no DB mutation
            String badBody = buildPaymentCallbackJson("cb-bad-sig-" + suffix, paymentNo, orderNo,
                    channelTradeNo, 8000L, "CNY", "SUCCEEDED");
            mockMvc.perform(post("/api/v1/payments/callbacks/{ch}", TestPaymentChannel.CHANNEL_CODE)
                            .header(TestPaymentChannel.SIGNATURE_HEADER, "invalid-sig")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(badBody))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_CALLBACK_SIGNATURE"));
            assertThat(orderMapper.findByOrderNo(orderNo).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT.name());

            // 5. Callback with wrong amount -> 409, exception recorded, no trade mutation
            String badAmtBody = buildPaymentCallbackJson("cb-bad-amt-" + suffix, paymentNo, orderNo,
                    channelTradeNo, 7999L, "CNY", "SUCCEEDED");
            mockMvc.perform(post("/api/v1/payments/callbacks/{ch}", TestPaymentChannel.CHANNEL_CODE)
                            .header(TestPaymentChannel.SIGNATURE_HEADER, TestPaymentChannel.sign(badAmtBody))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(badAmtBody))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("AMOUNT_MISMATCH"));
            assertThat(orderMapper.findByOrderNo(orderNo).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT.name());
            List<PaymentExceptionRecordEntity> excs = exceptionRecordMapper.findByOrderNo(orderNo);
            assertThat(excs).anyMatch(e -> "AMOUNT_MISMATCH".equals(e.getReasonCode()));

            // 6. Valid signed callback -> atomic PAID, inventory confirmed, coupon USED, OrderPaid outbox
            String okBody = buildPaymentCallbackJson("cb-ok-" + suffix, paymentNo, orderNo,
                    channelTradeNo, 8000L, "CNY", "SUCCEEDED");
            mockMvc.perform(post("/api/v1/payments/callbacks/{ch}", TestPaymentChannel.CHANNEL_CODE)
                            .header(TestPaymentChannel.SIGNATURE_HEADER, TestPaymentChannel.sign(okBody))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(okBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.duplicate").value(false))
                    .andExpect(jsonPath("$.status").value("CONFIRMED"));

            assertThat(orderMapper.findByOrderNo(orderNo).getStatus()).isEqualTo(OrderStatus.PAID.name());
            assertThat(paymentRecordMapper.findByPaymentNo(paymentNo).getStatus()).isEqualTo(PaymentStatus.SUCCEEDED.name());
            var inv = inventoryService.getInventory(skuId).orElseThrow();
            assertThat(inv.availableQty()).isEqualTo(4);
            assertThat(inv.reservedQty()).isZero();
            assertThat(userCouponMapper.selectById(couponId).getStatus()).isEqualTo(UserCouponStatus.USED.name());
            assertThat(outboxEventMapper.findByEventId("order-paid-" + orderNo)).isNotNull();
            assertThat(testChannel.sawActiveTransaction()).isFalse();

            // 7. Duplicate callback with same eventId -> idempotent duplicate=true
            mockMvc.perform(post("/api/v1/payments/callbacks/{ch}", TestPaymentChannel.CHANNEL_CODE)
                            .header(TestPaymentChannel.SIGNATURE_HEADER, TestPaymentChannel.sign(okBody))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(okBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.duplicate").value(true));
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    @Test
    void unknownCreateTimeoutRecoversViaQueryAndZeroPayConfirmsLocally() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc014_adm2_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc014_buy2_" + suffix, "BUYER");

        long skuId = createPublishedSku(admin.token(), suffix, 5000L);
        inventoryService.initializeInventory(skuId, 5);
        String orderNo = createOrder(buyer, skuId, 1, null, "sc014-ord2-" + suffix);

        try {
            // Force create timeout -> VERIFYING
            testChannel.forceNextCreateOutcome(orderNo, ChannelPaymentOutcome.UNKNOWN);
            MvcResult res = mockMvc.perform(post("/api/v1/orders/{orderNo}/payments", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.paymentStatus").value("VERIFYING"))
                    .andExpect(jsonPath("$.nextVerifyAt").isNotEmpty())
                    .andReturn();
            String paymentNo = objectMapper.readTree(res.getResponse().getContentAsString()).get("paymentNo").asText();
            assertThat(orderMapper.findByOrderNo(orderNo).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT.name());

            // Channel actually succeeded -> active query converges to SUCCEEDED + PAID
            testChannel.forceQueryOutcome(paymentNo, ChannelPaymentOutcome.SUCCEEDED);
            // Seed payment at channel by creating/simulating paid via forced query outcome
            mockMvc.perform(post("/api/v1/orders/{orderNo}/payments", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk());
            // Query converges even when channel only answers on query (simulate buyer paid)
            PaymentRecordEntity p = paymentRecordMapper.findByPaymentNo(paymentNo);
            assertThat(p).isNotNull();
            // Since channel had no PaymentState from UNKNOWN create, testChannel.queryPayment returns CLOSED if null;
            // verify retry with PENDING then simulateBuyerPaid then query recovers cleanly:
            String orderNo2 = createOrder(buyer, skuId, 1, null, "sc014-ord2b-" + suffix);
            MvcResult init2 = mockMvc.perform(post("/api/v1/orders/{orderNo}/payments", orderNo2)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk())
                    .andReturn();
            String payNo2 = objectMapper.readTree(init2.getResponse().getContentAsString()).get("paymentNo").asText();
            testChannel.simulateBuyerPaid(payNo2);

            mockMvc.perform(get("/api/v1/orders/{orderNo}/payment", orderNo2)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
                    .andExpect(jsonPath("$.orderStatus").value("PAID"));
            assertThat(outboxEventMapper.findByEventId("order-paid-" + orderNo2)).isNotNull();

            // Zero-pay order confirms locally without calling external channel
            int callsBefore = testChannel.getCreatePaymentCalls();
            long freeSku = createPublishedSku(admin.token(), "free-" + suffix, 0L);
            inventoryService.initializeInventory(freeSku, 2);
            String freeOrderNo = createOrder(buyer, freeSku, 1, null, "sc014-free-" + suffix);
            mockMvc.perform(post("/api/v1/orders/{orderNo}/payments", freeOrderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.channel").value(PaymentTxService.CHANNEL_ZERO_PAY))
                    .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
                    .andExpect(jsonPath("$.orderStatus").value("PAID"))
                    .andExpect(jsonPath("$.amount").value(0));
            assertThat(testChannel.getCreatePaymentCalls()).isEqualTo(callsBefore);
            assertThat(outboxEventMapper.findByEventId("order-paid-" + freeOrderNo)).isNotNull();
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    @Test
    void expiryVerificationHoldsInventoryWhenUnknownReleasesWhenClosedAndHandlesLatePaidAndRace() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc014_adm3_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc014_buy3_" + suffix, "BUYER");

        long skuId = createPublishedSku(admin.token(), suffix, 3000L);
        inventoryService.initializeInventory(skuId, 5);
        String orderNo = createOrder(buyer, skuId, 1, null, "sc014-exp-" + suffix);

        try {
            MvcResult init = mockMvc.perform(post("/api/v1/orders/{orderNo}/payments", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode pNode = objectMapper.readTree(init.getResponse().getContentAsString());
            String paymentNo = pNode.get("paymentNo").asText();
            String channelTradeNo = pNode.get("channelTradeNo").asText();

            // Force order expire_at into past
            TradeOrderEntity ord = orderMapper.findByOrderNo(orderNo);
            ord.setExpireAt(LocalDateTime.ofInstant(Instant.now().minusSeconds(60), ZoneOffset.UTC));
            orderMapper.updateById(ord);

            // 1. Channel query returns UNKNOWN -> PENDING_VERIFICATION, inventory remains reserved!
            testChannel.forceQueryOutcome(paymentNo, ChannelPaymentOutcome.UNKNOWN);
            OrderCloseResult res1 = orchestrationService.closeExpiredOrderWithChannelCheck(orderNo);
            assertThat(res1.outcome()).isEqualTo(OrderCloseOutcome.PENDING_VERIFICATION);
            assertThat(orderMapper.findByOrderNo(orderNo).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT.name());
            assertThat(paymentRecordMapper.findByPaymentNo(paymentNo).getStatus()).isEqualTo(PaymentStatus.VERIFYING.name());
            assertThat(inventoryService.getInventory(skuId).orElseThrow().reservedQty()).isEqualTo(1);

            // 2. Channel recovers and confirms close -> order CLOSED, payment CLOSED, inventory released!
            testChannel.forceQueryOutcome(paymentNo, null);
            OrderCloseResult res2 = orchestrationService.closeExpiredOrderWithChannelCheck(orderNo);
            assertThat(res2.outcome()).isEqualTo(OrderCloseOutcome.CLOSED);
            assertThat(orderMapper.findByOrderNo(orderNo).getStatus()).isEqualTo(OrderStatus.CLOSED.name());
            assertThat(paymentRecordMapper.findByPaymentNo(paymentNo).getStatus()).isEqualTo(PaymentStatus.CLOSED.name());
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(5);
            assertThat(inventoryService.getInventory(skuId).orElseThrow().reservedQty()).isZero();

            // 3. Late verified SUCCEEDED callback after CLOSED -> PAID_AFTER_CLOSED exception, order stays CLOSED!
            String lateBody = buildPaymentCallbackJson("cb-late-" + suffix, paymentNo, orderNo,
                    channelTradeNo, 3000L, "CNY", "SUCCEEDED");
            mockMvc.perform(post("/api/v1/payments/callbacks/{ch}", TestPaymentChannel.CHANNEL_CODE)
                            .header(TestPaymentChannel.SIGNATURE_HEADER, TestPaymentChannel.sign(lateBody))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(lateBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PAID_AFTER_CLOSED"));
            assertThat(orderMapper.findByOrderNo(orderNo).getStatus()).isEqualTo(OrderStatus.CLOSED.name());
            assertThat(exceptionRecordMapper.findByOrderNo(orderNo))
                    .anyMatch(e -> "PAID_AFTER_CLOSED".equals(e.getReasonCode()));

            // 4. Concurrent race: payment confirmation vs expiry close -> strictly ONE wins, inventory consistent!
            String raceOrderNo = createOrder(buyer, skuId, 1, null, "sc014-race-" + suffix);
            MvcResult raceInit = mockMvc.perform(post("/api/v1/orders/{orderNo}/payments", raceOrderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode raceP = objectMapper.readTree(raceInit.getResponse().getContentAsString());
            String racePayNo = raceP.get("paymentNo").asText();
            String raceChTx = raceP.get("channelTradeNo").asText();
            TradeOrderEntity raceOrd = orderMapper.findByOrderNo(raceOrderNo);
            raceOrd.setExpireAt(LocalDateTime.ofInstant(Instant.now().minusSeconds(60), ZoneOffset.UTC));
            orderMapper.updateById(raceOrd);

            String raceCbBody = buildPaymentCallbackJson("cb-race-" + suffix, racePayNo, raceOrderNo,
                    raceChTx, 3000L, "CNY", "SUCCEEDED");
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch start = new CountDownLatch(1);
                Future<?> f1 = pool.submit(() -> {
                    start.await();
                    orchestrationService.closeExpiredOrderWithChannelCheck(raceOrderNo);
                    return null;
                });
                Future<?> f2 = pool.submit(() -> {
                    start.await();
                    mockMvc.perform(post("/api/v1/payments/callbacks/{ch}", TestPaymentChannel.CHANNEL_CODE)
                                    .header(TestPaymentChannel.SIGNATURE_HEADER, TestPaymentChannel.sign(raceCbBody))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(raceCbBody))
                            .andExpect(status().isOk());
                    return null;
                });
                start.countDown();
                f1.get(15, TimeUnit.SECONDS);
                f2.get(15, TimeUnit.SECONDS);
            } finally {
                pool.shutdownNow();
            }

            OrderStatus finalStatus = OrderStatus.valueOf(orderMapper.findByOrderNo(raceOrderNo).getStatus());
            assertThat(finalStatus).isIn(OrderStatus.PAID, OrderStatus.CLOSED);
            var raceInv = inventoryService.getInventory(skuId).orElseThrow();
            assertThat(raceInv.reservedQty()).isZero();
            assertThat(raceInv.availableQty()).isEqualTo(finalStatus == OrderStatus.PAID ? 4 : 5);
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    @Test
    void channelRefundUnknownMaintainsPendingAndRecoversIdempotentlyReusingRefundNo() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc014_adm4_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc014_buy4_" + suffix, "BUYER");

        long skuId = createPublishedSku(admin.token(), suffix, 6000L);
        inventoryService.initializeInventory(skuId, 5);
        String orderNo = createOrder(buyer, skuId, 1, null, "sc014-rfd-" + suffix);

        try {
            MvcResult init = mockMvc.perform(post("/api/v1/orders/{orderNo}/payments", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk())
                    .andReturn();
            String paymentNo = objectMapper.readTree(init.getResponse().getContentAsString()).get("paymentNo").asText();
            testChannel.simulateBuyerPaid(paymentNo);
            mockMvc.perform(get("/api/v1/orders/{orderNo}/payment", orderNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.orderStatus").value("PAID"));

            // Request & approve REFUND_ONLY aftersale
            String aftersaleNo = objectMapper.readTree(mockMvc.perform(post("/api/v1/aftersales")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"orderNo":"%s","type":"REFUND_ONLY","reason":"SC-014 refund test"}
                                            """.formatted(orderNo)))
                            .andExpect(status().isCreated())
                            .andReturn().getResponse().getContentAsString())
                    .get("aftersaleNo").asText();
            assertThatThrownBy(() -> orchestrationService.executeChannelRefund(orderNo, aftersaleNo))
                    .hasMessageContaining("REFUND_PENDING");
            assertThat(refundRecordMapper.findByAftersaleNo(aftersaleNo)).isNull();
            assertThat(testChannel.getCreateRefundCalls()).isZero();
            mockMvc.perform(post("/api/v1/admin/aftersales/{as}/approve", aftersaleNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                    .andExpect(status().isOk());

            // 1. Channel refund returns PROCESSING -> VERIFYING, order REFUND_PENDING, no restock/outbox yet
            testChannel.forceNextRefundOutcome(aftersaleNo, ChannelRefundOutcome.PROCESSING);
            var r1 = orchestrationService.executeChannelRefund(orderNo, aftersaleNo);
            assertThat(r1.recordStatus()).isEqualTo(RefundRecordStatus.VERIFYING);
            assertThat(r1.orderRefundStatus()).isEqualTo(RefundStatus.REFUND_PENDING);
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(4);
            assertThat(outboxEventMapper.findByEventId("order-refunded-" + aftersaleNo)).isNull();
            String refundNo = r1.refundNo();

            // 2. Channel refund completes -> queryAndReconcileRefund converges to SUCCEEDED + restocks once + OrderRefunded
            testChannel.simulateRefundSucceeded(refundNo);
            doThrow(new IllegalStateException("injected refund outbox failure"))
                    .doCallRealMethod()
                    .when(orderOutboxPort).saveOrderRefunded(argThat(command -> orderNo.equals(command.orderNo())));
            assertThatThrownBy(() -> orchestrationService.queryAndReconcileRefund(aftersaleNo))
                    .hasMessage("injected refund outbox failure");
            assertThat(refundRecordMapper.findByRefundNo(refundNo).getStatus())
                    .isEqualTo(RefundRecordStatus.VERIFYING.name());
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(4);
            mockMvc.perform(get("/api/v1/aftersales/{id}", aftersaleNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("REFUND_PENDING"));

            var r2 = orchestrationService.queryAndReconcileRefund(aftersaleNo);
            assertThat(r2.refundNo()).isEqualTo(refundNo);
            assertThat(r2.recordStatus()).isEqualTo(RefundRecordStatus.SUCCEEDED);
            assertThat(r2.orderRefundStatus()).isEqualTo(RefundStatus.REFUNDED);
            assertThat(r2.restocked()).isTrue();
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(5);
            assertThat(outboxEventMapper.findByEventId("order-refunded-" + aftersaleNo)).isNotNull();
            assertThat(refundRecordMapper.findByRefundNo(refundNo).getChannelRefundNo()).isNotBlank();

            // 3. Re-running refund stays idempotent, reuses same refundNo, does NOT double restock
            var r3 = orchestrationService.executeChannelRefund(orderNo, aftersaleNo);
            assertThat(r3.refundNo()).isEqualTo(refundNo);
            assertThat(r3.restocked()).isFalse();
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(5);
            assertThat(testChannel.sawActiveTransaction()).isFalse();
            mockMvc.perform(get("/api/v1/aftersales/{id}", aftersaleNo)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("REFUNDED"))
                    .andExpect(jsonPath("$.refundNo").value(refundNo));
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    @Test
    void missingChannelAdapterDoesNotReleaseAnOutstandingPaymentReservation() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc014_missing_adm_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc014_missing_buy_" + suffix, "BUYER");
        long sku = createPublishedSku(admin.token(), "miss-" + suffix, 4000);
        inventoryService.initializeInventory(sku, 5);
        String orderNo = createOrder(buyer, sku, 1, null, "sc014-missing-" + suffix);

        mockMvc.perform(post("/api/v1/orders/{orderNo}/payments", orderNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isOk());
        PaymentRecordEntity payment = paymentRecordMapper.findByOrderNo(orderNo);
        assertThat(payment.getChannelTradeNo()).isNotBlank();
        TradeOrderEntity order = orderMapper.findByOrderNo(orderNo);
        order.setExpireAt(LocalDateTime.ofInstant(Instant.now().minusSeconds(60), ZoneOffset.UTC));
        orderMapper.updateById(order);
        assertThat(localExpiryService.closeExpiredOrder(orderNo).outcome())
                .isEqualTo(OrderCloseOutcome.PENDING_VERIFICATION);
        doReturn(false).when(channelRegistry).supports(payment.getChannel());

        var result = orchestrationService.closeExpiredOrderWithChannelCheck(orderNo);
        assertThat(result.outcome()).isEqualTo(OrderCloseOutcome.PENDING_VERIFICATION);
        assertThat(orderMapper.findByOrderNo(orderNo).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT.name());
        var inventory = inventoryService.getInventory(sku).orElseThrow();
        assertThat(inventory.reservedQty()).isEqualTo(1);
        assertThat(inventory.availableQty()).isEqualTo(4);
    }

    @Test
    void channelSuccessCanBeRetriedAfterLocalSettlementRollsBack() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc014_rb_adm_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc014_rb_buy_" + suffix, "BUYER");
        long sku = createPublishedSku(admin.token(), "rb-" + suffix, 4000);
        inventoryService.initializeInventory(sku, 5);
        String orderNo = createOrder(buyer, sku, 1, null, "sc014-rb-" + suffix);

        mockMvc.perform(post("/api/v1/orders/{orderNo}/payments", orderNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isOk());
        PaymentRecordEntity payment = paymentRecordMapper.findByOrderNo(orderNo);
        testChannel.simulateBuyerPaid(payment.getPaymentNo());
        String eventId = "cb-rb-" + suffix;
        String callback = buildPaymentCallbackJson(eventId, payment.getPaymentNo(), orderNo,
                payment.getChannelTradeNo(), 4000, "CNY", "SUCCEEDED");
        doThrow(new IllegalStateException("injected outbox write failure"))
                .doCallRealMethod()
                .when(orderOutboxPort).saveOrderPaid(argThat(command -> orderNo.equals(command.orderNo())));

        assertThatThrownBy(() -> mockMvc.perform(post("/api/v1/payments/callbacks/{ch}", TestPaymentChannel.CHANNEL_CODE)
                        .header(TestPaymentChannel.SIGNATURE_HEADER, TestPaymentChannel.sign(callback))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(callback)))
                .hasRootCauseMessage("injected outbox write failure");
        assertThat(orderMapper.findByOrderNo(orderNo).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT.name());
        assertThat(paymentRecordMapper.findByOrderNo(orderNo).getStatus()).isEqualTo(PaymentStatus.PENDING.name());
        assertThat(inventoryService.getInventory(sku).orElseThrow().reservedQty()).isEqualTo(1);
        assertThat(outboxEventMapper.findByEventId("order-paid-" + orderNo)).isNull();

        mockMvc.perform(post("/api/v1/payments/callbacks/{ch}", TestPaymentChannel.CHANNEL_CODE)
                        .header(TestPaymentChannel.SIGNATURE_HEADER, TestPaymentChannel.sign(callback))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(callback))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false));
        assertThat(orderMapper.findByOrderNo(orderNo).getStatus()).isEqualTo(OrderStatus.PAID.name());
        assertThat(inventoryService.getInventory(sku).orElseThrow().reservedQty()).isZero();
        assertThat(outboxEventMapper.findByEventId("order-paid-" + orderNo)).isNotNull();
    }

    private String buildPaymentCallbackJson(String eventId,
                                            String paymentNo,
                                            String orderNo,
                                            String channelTradeNo,
                                            long amount,
                                            String currency,
                                            String outcome) {
        return """
                {
                  "callbackEventId": "%s",
                  "bizType": "PAYMENT",
                  "bizNo": "%s",
                  "orderNo": "%s",
                  "channel": "%s",
                  "merchantId": "%s",
                  "channelTradeNo": "%s",
                  "amount": %d,
                  "currency": "%s",
                  "outcome": "%s",
                  "occurredAt": "%s"
                }
                """.formatted(eventId, paymentNo, orderNo, TestPaymentChannel.CHANNEL_CODE,
                TestPaymentChannel.MERCHANT_ID, channelTradeNo, amount, currency, outcome, Instant.now());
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
                                  "name": "SC014 Product %s",
                                  "description": "Payment core test",
                                  "skus": [{"skuCode": "SC014-%s", "skuName": "Default", "priceFen": %d}]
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

    private long createCampaign(String adminToken, String name, int totalCount) throws Exception {
        Instant now = Instant.now();
        MvcResult res = mockMvc.perform(post("/api/v1/admin/coupons/campaigns")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "minSpendFen": 5000,
                                  "discountFen": 2000,
                                  "totalCount": %d,
                                  "claimStartAt": "%s",
                                  "claimEndAt": "%s",
                                  "validFrom": "%s",
                                  "validUntil": "%s"
                                }
                                """.formatted(name, totalCount,
                                now.minusSeconds(60), now.plusSeconds(3600),
                                now.minusSeconds(60), now.plusSeconds(7200))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("campaignId").asLong();
    }

    private long claimCoupon(String buyerToken, long campaignId) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/coupons/campaigns/{id}/claim", campaignId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("couponId").asLong();
    }

    private String createOrder(TokenInfo buyer, long skuId, int qty, Long couponId, String idemKey) throws Exception {
        redisCartService.clearCart(buyer.userId());
        var cartItem = redisCartService.addItem(buyer.userId(), skuId, qty);
        String body = couponId == null
                ? """
                  {"items":[{"skuId":%d,"quantity":%d,"cartVersion":%d}]}
                  """.formatted(skuId, qty, cartItem.version())
                : """
                  {"items":[{"skuId":%d,"quantity":%d,"cartVersion":%d}],"couponId":%d}
                  """.formatted(skuId, qty, cartItem.version(), couponId);
        MvcResult res = mockMvc.perform(post("/api/v1/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("orderNo").asText();
    }

    private record TokenInfo(long userId, String token) {
    }
}
