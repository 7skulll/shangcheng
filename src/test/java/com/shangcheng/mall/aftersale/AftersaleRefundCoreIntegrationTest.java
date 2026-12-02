package com.shangcheng.mall.aftersale;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.cart.service.RedisCartService;
import com.shangcheng.mall.coupon.domain.UserCouponStatus;
import com.shangcheng.mall.coupon.mapper.UserCouponMapper;
import com.shangcheng.mall.coupon.service.CouponService;
import com.shangcheng.mall.coupon.web.CouponDtos;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.inventory.domain.InventoryActionType;
import com.shangcheng.mall.order.api.AftersaleHoldOutcome;
import com.shangcheng.mall.order.api.AftersaleHoldResult;
import com.shangcheng.mall.order.api.AftersaleReleaseOutcome;
import com.shangcheng.mall.order.api.AftersaleRestockResult;
import com.shangcheng.mall.order.api.OrderAftersaleSnapshot;
import com.shangcheng.mall.order.api.OrderAftersaleTradeService;
import com.shangcheng.mall.order.api.OrderFulfillmentService;
import com.shangcheng.mall.order.api.RefundExecutionResult;
import com.shangcheng.mall.order.domain.AftersaleType;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.RefundStatus;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.order.port.CartCheckoutItem;
import com.shangcheng.mall.order.port.OrderAddressReader;
import com.shangcheng.mall.order.port.OrderAddressSnapshot;
import com.shangcheng.mall.order.service.OrderApplicationService;
import com.shangcheng.mall.order.web.OrderResponse;
import com.shangcheng.mall.payment.domain.RefundRecordStatus;
import com.shangcheng.mall.payment.mapper.PaymentRecordMapper;
import com.shangcheng.mall.payment.mapper.RefundRecordMapper;
import com.shangcheng.mall.payment.service.MockPaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "MALL_DB_PASSWORD", matches = ".+")
class AftersaleRefundCoreIntegrationTest {

    @TestConfiguration
    static class Sc008TestConfig {

        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock(Instant.parse("2026-12-02T09:00:00Z"));
        }

        @Bean
        @Primary
        StubAddressReader stubAddressReader() {
            return new StubAddressReader();
        }
    }

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void set(Instant instant) {
            this.current.set(instant);
        }

        void advance(Duration duration) {
            this.current.updateAndGet(i -> i.plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }

    static class StubAddressReader implements OrderAddressReader {
        private final Map<String, OrderAddressSnapshot> store = new ConcurrentHashMap<>();

        void put(long userId, OrderAddressSnapshot snapshot) {
            store.put(userId + ":" + snapshot.addressId(), snapshot);
        }

        void clear() {
            store.clear();
        }

        @Override
        public Optional<OrderAddressSnapshot> findOwnedAddress(long userId, long addressId) {
            return Optional.ofNullable(store.get(userId + ":" + addressId));
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MutableClock clock;

    @Autowired
    private StubAddressReader addressReader;

    @Autowired
    private CouponService couponService;

    @Autowired
    private UserCouponMapper userCouponMapper;

    @Autowired
    private InventoryApplicationService inventoryService;

    @Autowired
    private RedisCartService redisCartService;

    @Autowired
    private OrderApplicationService orderService;

    @Autowired
    private MockPaymentService mockPaymentService;

    @Autowired
    private OrderFulfillmentService fulfillmentService;

    @Autowired
    private OrderAftersaleTradeService aftersaleTradeService;

    @Autowired
    private TradeOrderMapper orderMapper;

    @Autowired
    private PaymentRecordMapper paymentRecordMapper;

    @Autowired
    private RefundRecordMapper refundRecordMapper;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {
        clock.set(Instant.parse("2026-12-02T09:00:00Z"));
        addressReader.clear();
    }

    @Test
    void refundOnlyForCouponOrderRefundsPaidAmountRestocksOnceAndBlocksShipping() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc008_adm1_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc008_buy1_" + suffix, "BUYER");
        TokenInfo other = issueToken("sc008_oth1_" + suffix, "BUYER");

        long skuId = createPublishedSku(admin.token(), suffix, 10000L);
        inventoryService.initializeInventory(skuId, 10);

        Instant now = clock.instant();
        var camp = couponService.createCampaign(new CouponDtos.CreateCampaignRequest(
                "SC008 Coupon", 10000L, 2000L, 5,
                now.minusSeconds(60), now.plusSeconds(3600),
                now.minusSeconds(60), now.plusSeconds(7200)));
        long couponId = couponService.claimCoupon(buyer.userId(), camp.campaignId()).couponId();

        long addressId = 801L;
        addressReader.put(buyer.userId(), new OrderAddressSnapshot(
                addressId, "Li Si", "13800138001", "Shenzhen Nanshan Rd 8"));

        try {
            var cartItem = redisCartService.addItem(buyer.userId(), skuId, 2);
            OrderResponse order = orderService.createOrder(
                    buyer.userId(), "sc008-r1-" + suffix,
                    List.of(new CartCheckoutItem(skuId, 2, cartItem.version())),
                    couponId, addressId);
            assertThat(order.totalAmount()).isEqualTo(20000L);
            assertThat(order.payAmount()).isEqualTo(18000L);

            mockPaymentService.mockPay(buyer.userId(), order.orderNo());
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(8);

            // Snapshot & ownership check
            OrderAftersaleSnapshot snapshot = aftersaleTradeService.getOrderSnapshotForAftersale(buyer.userId(), order.orderNo());
            assertThat(snapshot.eligibleForRefundOnly()).isTrue();
            assertThat(snapshot.eligibleForReturnAndRefund()).isFalse();
            assertThat(snapshot.payAmount()).isEqualTo(18000L);
            assertThatThrownBy(() -> aftersaleTradeService.getOrderSnapshotForAftersale(other.userId(), order.orderNo()))
                    .isInstanceOf(TradeException.class);

            // Reserve hold -> idempotent retry -> blocks shipping
            String as1 = "AS-REJ-" + suffix;
            AftersaleHoldResult hold1 = aftersaleTradeService.reserveAftersale(
                    buyer.userId(), order.orderNo(), as1, AftersaleType.REFUND_ONLY);
            assertThat(hold1.outcome()).isEqualTo(AftersaleHoldOutcome.RESERVED);
            assertThat(hold1.refundableAmount()).isEqualTo(18000L);
            assertThat(aftersaleTradeService.reserveAftersale(
                    buyer.userId(), order.orderNo(), as1, AftersaleType.REFUND_ONLY).outcome())
                    .isEqualTo(AftersaleHoldOutcome.ALREADY_RESERVED);

            assertThatThrownBy(() -> fulfillmentService.markOrderShipped(order.orderNo()))
                    .isInstanceOf(TradeException.class)
                    .hasMessageContaining("active aftersale hold");

            // Reject -> release hold -> can re-apply
            assertThat(aftersaleTradeService.releaseAftersale(order.orderNo(), as1).outcome())
                    .isEqualTo(AftersaleReleaseOutcome.RELEASED);
            assertThat(aftersaleTradeService.releaseAftersale(order.orderNo(), as1).outcome())
                    .isEqualTo(AftersaleReleaseOutcome.ALREADY_RELEASED);

            String as2 = "AS-REF-" + suffix;
            aftersaleTradeService.reserveAftersale(buyer.userId(), order.orderNo(), as2, AftersaleType.REFUND_ONLY);

            // Buyer cannot invoke dev mock refund endpoint (403)
            mockMvc.perform(post("/api/v1/dev/refunds/mock-execute")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"orderNo": "%s", "aftersaleNo": "%s"}
                                    """.formatted(order.orderNo(), as2)))
                    .andExpect(status().isForbidden());

            // Admin simulates refund failure first -> FAILED, same refundNo retained, stock not yet restocked
            MvcResult failRes = mockMvc.perform(post("/api/v1/dev/refunds/mock-execute")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"orderNo": "%s", "aftersaleNo": "%s", "simulateFailure": true, "failureReason": "gateway timeout"}
                                    """.formatted(order.orderNo(), as2)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.recordStatus").value("FAILED"))
                    .andExpect(jsonPath("$.orderRefundStatus").value("REFUND_PENDING"))
                    .andReturn();
            String refundNo = objectMapper.readTree(failRes.getResponse().getContentAsString()).get("refundNo").asText();
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(8);

            // Retry with admin -> SUCCEEDED with SAME refundNo, amount == payAmount (18000), stock restocked 8 -> 10
            mockMvc.perform(post("/api/v1/dev/refunds/mock-execute")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"orderNo": "%s", "aftersaleNo": "%s", "simulateFailure": false}
                                    """.formatted(order.orderNo(), as2)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.refundNo").value(refundNo))
                    .andExpect(jsonPath("$.amount").value(18000))
                    .andExpect(jsonPath("$.recordStatus").value("SUCCEEDED"))
                    .andExpect(jsonPath("$.orderRefundStatus").value("REFUNDED"))
                    .andExpect(jsonPath("$.restocked").value(true));

            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(10);
            assertThat(inventoryService.hasAftersaleRestock(as2, InventoryActionType.REFUND_RESTOCK)).isTrue();

            // Repeat refund execution is idempotent: same refundNo, NO second restock
            RefundExecutionResult retryResult = aftersaleTradeService.executeMockRefund(order.orderNo(), as2);
            assertThat(retryResult.refundNo()).isEqualTo(refundNo);
            assertThat(retryResult.recordStatus()).isEqualTo(RefundRecordStatus.SUCCEEDED);
            assertThat(retryResult.restocked()).isFalse();
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(10);

            // Payment record preserves original amount; coupon stays USED; cannot ship or re-apply aftersale
            assertThat(paymentRecordMapper.findByOrderNo(order.orderNo()).getAmount()).isEqualTo(18000L);
            assertThat(userCouponMapper.selectById(couponId).getStatus()).isEqualTo(UserCouponStatus.USED.name());
            assertThatThrownBy(() -> fulfillmentService.markOrderShipped(order.orderNo()))
                    .isInstanceOf(TradeException.class)
                    .hasMessageContaining("already been refunded");
            assertThatThrownBy(() -> aftersaleTradeService.reserveAftersale(
                    buyer.userId(), order.orderNo(), "AS-AGAIN-" + suffix, AftersaleType.REFUND_ONLY))
                    .isInstanceOf(TradeException.class)
                    .hasMessageContaining("already been refunded");
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    @Test
    void returnAndRefundRequiresAcceptanceBeforeRefundRestocksOnceAndEnforcesSevenDayWindow() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc008_adm2_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc008_buy2_" + suffix, "BUYER");

        long skuId = createPublishedSku(admin.token(), suffix, 15000L);
        inventoryService.initializeInventory(skuId, 10);

        long addressId = 802L;
        addressReader.put(buyer.userId(), new OrderAddressSnapshot(
                addressId, "Wang Wu", "13800138002", "Hangzhou Xihu Rd 9"));

        try {
            OrderResponse completed1 = createPaidShippedCompletedOrder(buyer.userId(), skuId, 2, addressId, "ret1-" + suffix);
            OrderResponse completed2 = createPaidShippedCompletedOrder(buyer.userId(), skuId, 1, addressId, "ret2-" + suffix);
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(7);

            String asRet = "AS-RET-" + suffix;
            aftersaleTradeService.reserveAftersale(
                    buyer.userId(), completed1.orderNo(), asRet, AftersaleType.RETURN_AND_REFUND);

            // Refund BEFORE return acceptance is rejected
            assertThatThrownBy(() -> aftersaleTradeService.executeMockRefund(completed1.orderNo(), asRet))
                    .isInstanceOf(TradeException.class)
                    .hasMessageContaining("return acceptance restock");

            // Return acceptance restocks sold qty once (7 -> 9); repeat acceptance is idempotent
            AftersaleRestockResult restock1 = aftersaleTradeService.restockForReturnAcceptance(completed1.orderNo(), asRet);
            assertThat(restock1.restocked()).isTrue();
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(9);

            AftersaleRestockResult restock2 = aftersaleTradeService.restockForReturnAcceptance(completed1.orderNo(), asRet);
            assertThat(restock2.restocked()).isFalse();
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(9);

            // Refund fails once, then retries and succeeds with same refundNo WITHOUT restocking again
            RefundExecutionResult failed = aftersaleTradeService.executeMockRefund(
                    completed1.orderNo(), asRet, true, "temporary failure");
            assertThat(failed.recordStatus()).isEqualTo(RefundRecordStatus.FAILED);

            RefundExecutionResult succeeded = aftersaleTradeService.executeMockRefund(completed1.orderNo(), asRet);
            assertThat(succeeded.refundNo()).isEqualTo(failed.refundNo());
            assertThat(succeeded.recordStatus()).isEqualTo(RefundRecordStatus.SUCCEEDED);
            assertThat(succeeded.restocked()).isFalse();
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(9);

            // Advance past 7-day return window -> completed2 cannot apply RETURN_AND_REFUND
            clock.advance(Duration.ofDays(7).plusSeconds(1));
            assertThatThrownBy(() -> aftersaleTradeService.reserveAftersale(
                    buyer.userId(), completed2.orderNo(), "AS-LATE-" + suffix, AftersaleType.RETURN_AND_REFUND))
                    .isInstanceOf(TradeException.class)
                    .hasMessageContaining("expired");
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    @Test
    void concurrentAftersaleHoldsAndShipVsRefundRaceAreArbitratedByOrderRowLock() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc008_adm3_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc008_buy3_" + suffix, "BUYER");

        long skuId = createPublishedSku(admin.token(), suffix, 5000L);
        inventoryService.initializeInventory(skuId, 50);

        long addressId = 803L;
        addressReader.put(buyer.userId(), new OrderAddressSnapshot(
                addressId, "Zhao Liu", "13800138003", "Shanghai JingAn Rd 10"));

        try {
            // Part A: 10 concurrent distinct aftersaleNos compete for the SAME paid order -> exactly 1 wins
            OrderResponse raceOrder = createPaidOrder(buyer.userId(), skuId, 1, addressId, "holdrace-" + suffix);
            int threads = 10;
            ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch start = new CountDownLatch(1);
            AtomicInteger wins = new AtomicInteger();
            AtomicInteger conflicts = new AtomicInteger();
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final String asNo = "AS-RACE-" + suffix + "-" + i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        aftersaleTradeService.reserveAftersale(
                                buyer.userId(), raceOrder.orderNo(), asNo, AftersaleType.REFUND_ONLY);
                        wins.incrementAndGet();
                    } catch (TradeException e) {
                        conflicts.incrementAndGet();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
            pool.shutdownNow();

            assertThat(wins.get()).isEqualTo(1);
            assertThat(conflicts.get()).isEqualTo(9);

            // Part B: Ship vs REFUND_ONLY hold race across 5 paid orders -> strictly one wins per order
            for (int round = 0; round < 5; round++) {
                OrderResponse o = createPaidOrder(buyer.userId(), skuId, 1, addressId, "shiprace-" + suffix + "-" + round);
                String asNo = "AS-SHIP-" + suffix + "-" + round;
                ExecutorService racePool = Executors.newFixedThreadPool(2);
                CountDownLatch rdy = new CountDownLatch(2);
                CountDownLatch go = new CountDownLatch(1);
                AtomicInteger shipWins = new AtomicInteger();
                AtomicInteger holdWins = new AtomicInteger();

                Future<?> fShip = racePool.submit(() -> {
                    rdy.countDown();
                    try {
                        go.await();
                        fulfillmentService.markOrderShipped(o.orderNo());
                        shipWins.incrementAndGet();
                    } catch (TradeException ignored) {
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
                Future<?> fHold = racePool.submit(() -> {
                    rdy.countDown();
                    try {
                        go.await();
                        aftersaleTradeService.reserveAftersale(buyer.userId(), o.orderNo(), asNo, AftersaleType.REFUND_ONLY);
                        holdWins.incrementAndGet();
                    } catch (TradeException ignored) {
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
                assertThat(rdy.await(5, TimeUnit.SECONDS)).isTrue();
                go.countDown();
                fShip.get(15, TimeUnit.SECONDS);
                fHold.get(15, TimeUnit.SECONDS);
                racePool.shutdownNow();

                assertThat(shipWins.get() + holdWins.get()).isEqualTo(1);
                TradeOrderEntity persisted = orderMapper.findByOrderNo(o.orderNo());
                if (shipWins.get() == 1) {
                    assertThat(persisted.getStatus()).isEqualTo(OrderStatus.SHIPPED.name());
                    assertThat(persisted.getActiveAftersaleNo()).isNull();
                } else {
                    assertThat(persisted.getStatus()).isEqualTo(OrderStatus.PAID.name());
                    assertThat(persisted.getActiveAftersaleNo()).isEqualTo(asNo);
                }
            }
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    @Test
    void callerExceptionRollsBackAftersaleHoldRestockAndRefundAtomically() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc008_adm4_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc008_buy4_" + suffix, "BUYER");

        long skuId = createPublishedSku(admin.token(), suffix, 8000L);
        inventoryService.initializeInventory(skuId, 10);

        long addressId = 804L;
        addressReader.put(buyer.userId(), new OrderAddressSnapshot(
                addressId, "Sun Qi", "13800138004", "Chengdu Gaoxin Rd 11"));

        try {
            // 1) Caller fails after reserveAftersale -> order hold rolls back
            OrderResponse paidOrder = createPaidOrder(buyer.userId(), skuId, 2, addressId, "rb-hold-" + suffix);
            String asRbHold = "AS-RB-HOLD-" + suffix;
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                aftersaleTradeService.reserveAftersale(buyer.userId(), paidOrder.orderNo(), asRbHold, AftersaleType.REFUND_ONLY);
                throw new IllegalStateException("Simulated ticket insert failure");
            })).isInstanceOf(IllegalStateException.class);
            assertThat(orderMapper.findByOrderNo(paidOrder.orderNo()).getActiveAftersaleNo()).isNull();

            // 2) Caller fails after executeMockRefund (REFUND_ONLY) -> refund_record, order status, and inventory restock ALL roll back
            aftersaleTradeService.reserveAftersale(buyer.userId(), paidOrder.orderNo(), asRbHold, AftersaleType.REFUND_ONLY);
            int availBeforeRefund = inventoryService.getInventory(skuId).orElseThrow().availableQty();
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                aftersaleTradeService.executeMockRefund(paidOrder.orderNo(), asRbHold);
                throw new IllegalStateException("Simulated ticket refund status update failure");
            })).isInstanceOf(IllegalStateException.class);
            assertThat(refundRecordMapper.findByAftersaleNo(asRbHold)).isNull();
            assertThat(orderMapper.findByOrderNo(paidOrder.orderNo()).getRefundStatus()).isEqualTo(RefundStatus.NONE.name());
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(availBeforeRefund);
            assertThat(inventoryService.hasAftersaleRestock(asRbHold, InventoryActionType.REFUND_RESTOCK)).isFalse();

            // 3) Caller fails after restockForReturnAcceptance -> inventory & RETURN_RESTOCK ledger roll back
            OrderResponse completedOrder = createPaidShippedCompletedOrder(buyer.userId(), skuId, 2, addressId, "rb-ret-" + suffix);
            String asRbRet = "AS-RB-RET-" + suffix;
            aftersaleTradeService.reserveAftersale(buyer.userId(), completedOrder.orderNo(), asRbRet, AftersaleType.RETURN_AND_REFUND);
            int availBeforeReturn = inventoryService.getInventory(skuId).orElseThrow().availableQty();
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                aftersaleTradeService.restockForReturnAcceptance(completedOrder.orderNo(), asRbRet);
                throw new IllegalStateException("Simulated return acceptance ticket update failure");
            })).isInstanceOf(IllegalStateException.class);
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(availBeforeReturn);
            assertThat(inventoryService.hasAftersaleRestock(asRbRet, InventoryActionType.RETURN_RESTOCK)).isFalse();
            assertThat(orderMapper.findByOrderNo(completedOrder.orderNo()).getRefundStatus()).isEqualTo(RefundStatus.NONE.name());
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    private OrderResponse createPaidOrder(long userId, long skuId, int qty, long addressId, String idemKey) {
        var cartItem = redisCartService.addItem(userId, skuId, qty);
        OrderResponse order = orderService.createOrder(
                userId, idemKey,
                List.of(new CartCheckoutItem(skuId, qty, cartItem.version())),
                null, addressId);
        mockPaymentService.mockPay(userId, order.orderNo());
        return order;
    }

    private OrderResponse createPaidShippedCompletedOrder(long userId, long skuId, int qty, long addressId, String idemKey) {
        OrderResponse order = createPaidOrder(userId, skuId, qty, addressId, idemKey);
        fulfillmentService.markOrderShipped(order.orderNo());
        fulfillmentService.confirmOrderReceived(userId, order.orderNo());
        return order;
    }

    private long createPublishedSku(String adminToken, String suffix, long priceFen) throws Exception {
        MvcResult createRes = mockMvc.perform(post("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "SC008 Product %s",
                                  "description": "Test",
                                  "skus": [{"skuCode": "SC008-%s", "skuName": "Std", "priceFen": %d}]
                                }
                                """.formatted(suffix, suffix, priceFen)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode created = objectMapper.readTree(createRes.getResponse().getContentAsString());
        long productId = created.get("productId").asLong();
        long skuId = created.get("skus").get(0).get("skuId").asLong();

        mockMvc.perform(post("/api/v1/admin/products/{id}/publish", productId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        return skuId;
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
}
