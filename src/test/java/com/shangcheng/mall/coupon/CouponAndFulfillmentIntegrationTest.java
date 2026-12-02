package com.shangcheng.mall.coupon;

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
import com.shangcheng.mall.coupon.domain.CouponException;
import com.shangcheng.mall.coupon.domain.UserCouponEntity;
import com.shangcheng.mall.coupon.domain.UserCouponStatus;
import com.shangcheng.mall.coupon.mapper.CouponCampaignMapper;
import com.shangcheng.mall.coupon.mapper.UserCouponMapper;
import com.shangcheng.mall.coupon.service.CouponService;
import com.shangcheng.mall.coupon.web.CouponDtos;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.inventory.api.InventorySnapshot;
import com.shangcheng.mall.inventory.domain.InsufficientInventoryException;
import com.shangcheng.mall.order.api.OrderCloseOutcome;
import com.shangcheng.mall.order.api.OrderCloseResult;
import com.shangcheng.mall.order.api.OrderExpiryService;
import com.shangcheng.mall.order.api.OrderFulfillmentOutcome;
import com.shangcheng.mall.order.api.OrderFulfillmentResult;
import com.shangcheng.mall.order.api.OrderFulfillmentService;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.order.port.CartCheckoutItem;
import com.shangcheng.mall.order.port.OrderAddressReader;
import com.shangcheng.mall.order.port.OrderAddressSnapshot;
import com.shangcheng.mall.order.service.OrderApplicationService;
import com.shangcheng.mall.order.service.OrderRequestHasher;
import com.shangcheng.mall.order.web.OrderResponse;
import com.shangcheng.mall.payment.service.MockPaymentService;
import com.shangcheng.mall.payment.web.MockPayResponse;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "MALL_DB_PASSWORD", matches = ".+")
class CouponAndFulfillmentIntegrationTest {

    @TestConfiguration
    static class Sc005TestConfig {

        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock(Instant.parse("2026-12-02T08:00:00Z"));
        }

        @Bean
        @Primary
        StubOrderAddressReader stubOrderAddressReader() {
            return new StubOrderAddressReader();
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

    static class StubOrderAddressReader implements OrderAddressReader {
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
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MutableClock clock;

    @Autowired
    private StubOrderAddressReader addressReader;

    @Autowired
    private CouponService couponService;

    @Autowired
    private CouponCampaignMapper campaignMapper;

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
    private OrderExpiryService orderExpiryService;

    @Autowired
    private OrderFulfillmentService fulfillmentService;

    @BeforeEach
    void setUp() {
        clock.set(Instant.parse("2026-12-02T08:00:00Z"));
        addressReader.clear();
    }

    @Test
    void campaignListExcludesFutureClosedAndExpiredWindowsAndExpiredClaimKeepsStock() throws Exception {
        Instant now = clock.instant();
        CouponDtos.CampaignResponse active = couponService.createCampaign(new CouponDtos.CreateCampaignRequest(
                "Open", 1000L, 100L, 1, now, now.plusSeconds(60), now, now.plusSeconds(300)));
        CouponDtos.CampaignResponse future = couponService.createCampaign(new CouponDtos.CreateCampaignRequest(
                "Future", 1000L, 100L, 1, now.plusSeconds(1), now.plusSeconds(60), now, now.plusSeconds(300)));
        CouponDtos.CampaignResponse closed = couponService.createCampaign(new CouponDtos.CreateCampaignRequest(
                "Closed", 1000L, 100L, 1, now.minusSeconds(60), now.minusSeconds(1), now, now.plusSeconds(300)));
        CouponDtos.CampaignResponse expired = couponService.createCampaign(new CouponDtos.CreateCampaignRequest(
                "Expired", 1000L, 100L, 1, now.minusSeconds(60), now.plusSeconds(60), now.minusSeconds(60), now));

        MvcResult result = mockMvc.perform(get("/api/v1/coupons/campaigns"))
                .andExpect(status().isOk())
                .andReturn();
        List<Long> listedIds = new ArrayList<>();
        objectMapper.readTree(result.getResponse().getContentAsString())
                .forEach(item -> listedIds.add(item.path("campaignId").asLong()));
        assertThat(listedIds).contains(active.campaignId())
                .doesNotContain(future.campaignId(), closed.campaignId(), expired.campaignId());

        TokenInfo buyer = issueToken("expiry-" + UUID.randomUUID(), "BUYER");
        mockMvc.perform(post("/api/v1/coupons/campaigns/{campaignId}/claim", expired.campaignId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_COUPON_EXPIRED"));
        assertThat(campaignMapper.selectById(expired.campaignId()).getRemainingCount()).isEqualTo(1);
    }

    @Test
    void concurrentCampaignClaimRespectsStockLimitAndPerUserUniqueness() throws Exception {
        Instant now = clock.instant();
        CouponDtos.CampaignResponse campaign = couponService.createCampaign(new CouponDtos.CreateCampaignRequest(
                "Flash 10 Coupons",
                10000L,
                2000L,
                10,
                now.minusSeconds(60),
                now.plusSeconds(3600),
                now.minusSeconds(60),
                now.plusSeconds(7200)));

        // 100 distinct users race for 10 coupons simultaneously
        int userCount = 100;
        ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
        CountDownLatch ready = new CountDownLatch(userCount);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger claimed = new AtomicInteger();
        AtomicInteger soldOut = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        long baseUserId = 900_000L + Math.abs(UUID.randomUUID().hashCode() % 100_000);
        for (int i = 0; i < userCount; i++) {
            final long userId = baseUserId + i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    couponService.claimCoupon(userId, campaign.campaignId());
                    claimed.incrementAndGet();
                } catch (CouponException e) {
                    if ("COUPON_SOLD_OUT".equals(e.getCode())) {
                        soldOut.incrementAndGet();
                    } else {
                        throw e;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }
        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<?> f : futures) {
            f.get(20, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertThat(claimed.get()).isEqualTo(10);
        assertThat(soldOut.get()).isEqualTo(90);
        assertThat(campaignMapper.selectById(campaign.campaignId()).getRemainingCount()).isZero();
        Integer dbRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_coupon WHERE campaign_id = ?", Integer.class, campaign.campaignId());
        assertThat(dbRows).isEqualTo(10);

        // Same user fires 10 concurrent claims on a fresh campaign -> exactly 1 succeeds and remainingCount decreases by 1
        CouponDtos.CampaignResponse singleUserCampaign = couponService.createCampaign(new CouponDtos.CreateCampaignRequest(
                "Single User Dedupe",
                10000L,
                1500L,
                10,
                now.minusSeconds(60),
                now.plusSeconds(3600),
                now.minusSeconds(60),
                now.plusSeconds(7200)));

        long sameUserId = baseUserId + 9999;
        ExecutorService pool2 = Executors.newFixedThreadPool(10);
        CountDownLatch ready2 = new CountDownLatch(10);
        CountDownLatch start2 = new CountDownLatch(1);
        AtomicInteger sameUserSuccess = new AtomicInteger();
        AtomicInteger sameUserDuplicate = new AtomicInteger();
        List<Future<?>> futures2 = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            futures2.add(pool2.submit(() -> {
                ready2.countDown();
                try {
                    start2.await();
                    couponService.claimCoupon(sameUserId, singleUserCampaign.campaignId());
                    sameUserSuccess.incrementAndGet();
                } catch (CouponException e) {
                    if ("COUPON_ALREADY_CLAIMED".equals(e.getCode())) {
                        sameUserDuplicate.incrementAndGet();
                    } else {
                        throw e;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }
        assertThat(ready2.await(10, TimeUnit.SECONDS)).isTrue();
        start2.countDown();
        for (Future<?> f : futures2) {
            f.get(20, TimeUnit.SECONDS);
        }
        pool2.shutdownNow();

        assertThat(sameUserSuccess.get()).isEqualTo(1);
        assertThat(sameUserDuplicate.get()).isEqualTo(9);
        assertThat(campaignMapper.selectById(singleUserCampaign.campaignId()).getRemainingCount()).isEqualTo(9);
    }

    @Test
    void couponCheckoutAddressSnapshotPaymentFulfillmentAndIdempotency() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc005_admin_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc005_buyer_" + suffix, "BUYER");
        TokenInfo otherBuyer = issueToken("sc005_other_" + suffix, "BUYER");

        long skuId = createPublishedProductSku(admin.token(), suffix, 10000L);
        inventoryService.initializeInventory(skuId, 10);

        Instant now = clock.instant();
        // Admin creates coupon campaign via HTTP
        MvcResult campRes = mockMvc.perform(post("/api/v1/admin/coupons/campaigns")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Full 10000 Minus 2000",
                                  "minSpendFen": 10000,
                                  "discountFen": 2000,
                                  "totalCount": 5,
                                  "claimStartAt": "%s",
                                  "claimEndAt": "%s",
                                  "validFrom": "%s",
                                  "validUntil": "%s"
                                }
                                """.formatted(
                                now.minusSeconds(60), now.plusSeconds(3600),
                                now.minusSeconds(60), now.plusSeconds(7200))))
                .andExpect(status().isCreated())
                .andReturn();
        long campaignId = objectMapper.readTree(campRes.getResponse().getContentAsString()).get("campaignId").asLong();

        // Buyer claims coupon via HTTP
        MvcResult claimRes = mockMvc.perform(post("/api/v1/coupons/campaigns/{id}/claim", campaignId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andReturn();
        long couponId = objectMapper.readTree(claimRes.getResponse().getContentAsString()).get("couponId").asLong();

        // Buyer lists own coupons
        mockMvc.perform(get("/api/v1/coupons/my")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].couponId").value(couponId));

        long addressId = 501L;
        addressReader.put(buyer.userId(), new OrderAddressSnapshot(
                addressId, "Zhang San", "13800138000", "Beijing Chaoyang Rd 1"));

        try {
            var cartItem = redisCartService.addItem(buyer.userId(), skuId, 2);
            String idemKey = "sc005-idem-" + suffix;

            // Create order with coupon + address via HTTP
            MvcResult orderRes = mockMvc.perform(post("/api/v1/orders")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                            .header("Idempotency-Key", idemKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "items": [{"skuId": %d, "quantity": 2, "cartVersion": %d}],
                                      "couponId": %d,
                                      "addressId": %d
                                    }
                                    """.formatted(skuId, cartItem.version(), couponId, addressId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalAmount").value(20000))
                    .andExpect(jsonPath("$.couponId").value(couponId))
                    .andExpect(jsonPath("$.discountAmount").value(2000))
                    .andExpect(jsonPath("$.payAmount").value(18000))
                    .andExpect(jsonPath("$.address.receiverName").value("Zhang San"))
                    .andReturn();
            String orderNo = objectMapper.readTree(orderRes.getResponse().getContentAsString()).get("orderNo").asText();

            // Coupon is LOCKED to orderNo
            UserCouponEntity lockedCoupon = userCouponMapper.selectById(couponId);
            assertThat(lockedCoupon.getStatus()).isEqualTo(UserCouponStatus.LOCKED.name());
            assertThat(lockedCoupon.getLockedOrderNo()).isEqualTo(orderNo);

            // Idempotent retry with identical couponId and addressId returns same order
            mockMvc.perform(post("/api/v1/orders")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                            .header("Idempotency-Key", idemKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "items": [{"skuId": %d, "quantity": 2, "cartVersion": %d}],
                                      "couponId": %d,
                                      "addressId": %d
                                    }
                                    """.formatted(skuId, cartItem.version(), couponId, addressId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.orderNo").value(orderNo));

            // Same Idempotency-Key with different couponId or addressId -> 409 CONFLICT
            mockMvc.perform(post("/api/v1/orders")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                            .header("Idempotency-Key", idemKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "items": [{"skuId": %d, "quantity": 2, "cartVersion": %d}],
                                      "couponId": %d,
                                      "addressId": %d
                                    }
                                    """.formatted(skuId, cartItem.version(), couponId + 999, addressId)))
                    .andExpect(status().isConflict());

            mockMvc.perform(post("/api/v1/orders")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                            .header("Idempotency-Key", idemKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "items": [{"skuId": %d, "quantity": 2, "cartVersion": %d}],
                                      "couponId": %d,
                                      "addressId": %d
                                    }
                                    """.formatted(skuId, cartItem.version(), couponId, addressId + 1)))
                    .andExpect(status().isConflict());

            // Modifying address book later does NOT mutate order's saved snapshot
            addressReader.put(buyer.userId(), new OrderAddressSnapshot(
                    addressId, "Changed Name", "13900000000", "Shanghai Pudong"));
            OrderResponse detailBeforeShip = orderService.getOrderDetail(buyer.userId(), orderNo);
            assertThat(detailBeforeShip.address().receiverName()).isEqualTo("Zhang San");
            assertThat(detailBeforeShip.address().receiverAddress()).isEqualTo("Beijing Chaoyang Rd 1");

            // Cannot ship unpaid order
            assertThatThrownBy(() -> fulfillmentService.markOrderShipped(orderNo))
                    .isInstanceOf(TradeException.class);

            // Mock pay -> PAID, coupon becomes USED, inventory settled once
            MockPayResponse pay1 = mockPaymentService.mockPay(buyer.userId(), orderNo);
            assertThat(pay1.orderStatus()).isEqualTo(OrderStatus.PAID);
            assertThat(pay1.amount()).isEqualTo(18000L);
            UserCouponEntity usedCoupon = userCouponMapper.selectById(couponId);
            assertThat(usedCoupon.getStatus()).isEqualTo(UserCouponStatus.USED.name());
            assertThat(usedCoupon.getUsedAt()).isNotNull();

            InventorySnapshot invAfterPay = inventoryService.getInventory(skuId).orElseThrow();
            assertThat(invAfterPay.availableQty()).isEqualTo(8);
            assertThat(invAfterPay.reservedQty()).isZero();

            // Ship order: PAID -> SHIPPED; retry returns ALREADY_SHIPPED
            OrderFulfillmentResult ship1 = fulfillmentService.markOrderShipped(orderNo);
            assertThat(ship1.status()).isEqualTo(OrderStatus.SHIPPED);
            assertThat(ship1.outcome()).isEqualTo(OrderFulfillmentOutcome.SHIPPED);

            OrderFulfillmentResult ship2 = fulfillmentService.markOrderShipped(orderNo);
            assertThat(ship2.status()).isEqualTo(OrderStatus.SHIPPED);
            assertThat(ship2.outcome()).isEqualTo(OrderFulfillmentOutcome.ALREADY_SHIPPED);

            // Repeat mockPay & late closeExpiredOrder on SHIPPED order preserve SHIPPED state
            MockPayResponse payOnShipped = mockPaymentService.mockPay(buyer.userId(), orderNo);
            assertThat(payOnShipped.paymentNo()).isEqualTo(pay1.paymentNo());
            assertThat(payOnShipped.orderStatus()).isEqualTo(OrderStatus.SHIPPED);

            clock.advance(Duration.ofHours(1));
            OrderCloseResult closeOnShipped = orderExpiryService.closeExpiredOrder(orderNo);
            assertThat(closeOnShipped.outcome()).isEqualTo(OrderCloseOutcome.ALREADY_PAID);
            assertThat(closeOnShipped.currentStatus()).isEqualTo(OrderStatus.SHIPPED);

            // Other buyer cannot confirm receipt -> 403
            assertThatThrownBy(() -> fulfillmentService.confirmOrderReceived(otherBuyer.userId(), orderNo))
                    .isInstanceOf(TradeException.class)
                    .hasMessageContaining("Access denied");

            // Owner confirms receipt: SHIPPED -> COMPLETED; retry returns ALREADY_COMPLETED
            OrderFulfillmentResult recv1 = fulfillmentService.confirmOrderReceived(buyer.userId(), orderNo);
            assertThat(recv1.status()).isEqualTo(OrderStatus.COMPLETED);
            assertThat(recv1.outcome()).isEqualTo(OrderFulfillmentOutcome.COMPLETED);

            OrderFulfillmentResult recv2 = fulfillmentService.confirmOrderReceived(buyer.userId(), orderNo);
            assertThat(recv2.status()).isEqualTo(OrderStatus.COMPLETED);
            assertThat(recv2.outcome()).isEqualTo(OrderFulfillmentOutcome.ALREADY_COMPLETED);

            OrderFulfillmentResult shipOnCompleted = fulfillmentService.markOrderShipped(orderNo);
            assertThat(shipOnCompleted.status()).isEqualTo(OrderStatus.COMPLETED);
            assertThat(shipOnCompleted.outcome()).isEqualTo(OrderFulfillmentOutcome.ALREADY_SHIPPED);
            assertThat(shipOnCompleted.transitionedAt()).isEqualTo(ship1.transitionedAt());

            // Repeat mockPay & late closeExpiredOrder on COMPLETED order preserve COMPLETED state
            MockPayResponse payOnCompleted = mockPaymentService.mockPay(buyer.userId(), orderNo);
            assertThat(payOnCompleted.paymentNo()).isEqualTo(pay1.paymentNo());
            assertThat(payOnCompleted.orderStatus()).isEqualTo(OrderStatus.COMPLETED);

            OrderCloseResult closeOnCompleted = orderExpiryService.closeExpiredOrder(orderNo);
            assertThat(closeOnCompleted.outcome()).isEqualTo(OrderCloseOutcome.ALREADY_PAID);
            assertThat(closeOnCompleted.currentStatus()).isEqualTo(OrderStatus.COMPLETED);
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    @Test
    void twoOrdersCompetingForOneCouponAndRollbackOnInventoryOrCouponConflict() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc005_adm2_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc005_buy2_" + suffix, "BUYER");

        long skuId = createPublishedProductSku(admin.token(), suffix, 10000L);
        inventoryService.initializeInventory(skuId, 10);

        Instant now = clock.instant();
        CouponDtos.CampaignResponse camp = couponService.createCampaign(new CouponDtos.CreateCampaignRequest(
                "One Coupon Race",
                10000L,
                2000L,
                5,
                now.minusSeconds(60),
                now.plusSeconds(3600),
                now.minusSeconds(60),
                now.plusSeconds(7200)));
        long couponId = couponService.claimCoupon(buyer.userId(), camp.campaignId()).couponId();

        try {
            // Case A: Insufficient inventory rolls back coupon lock atomically
            var tooMany = redisCartService.addItem(buyer.userId(), skuId, 20);
            assertThatThrownBy(() -> orderService.createOrder(
                    buyer.userId(),
                    "rb-inv-" + suffix,
                    List.of(new CartCheckoutItem(skuId, 20, tooMany.version())),
                    couponId,
                    null))
                    .isInstanceOf(InsufficientInventoryException.class);
            assertThat(userCouponMapper.selectById(couponId).getStatus()).isEqualTo(UserCouponStatus.AVAILABLE.name());
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(10);

            // Case B: Coupon threshold / payAmount <= 0 rolls back cleanly
            CouponDtos.CampaignResponse hugeDiscount = couponService.createCampaign(new CouponDtos.CreateCampaignRequest(
                    "Over Discount",
                    5000L,
                    10000L,
                    5,
                    now.minusSeconds(60),
                    now.plusSeconds(3600),
                    now.minusSeconds(60),
                    now.plusSeconds(7200)));
            long overCouponId = couponService.claimCoupon(buyer.userId(), hugeDiscount.campaignId()).couponId();

            redisCartService.clearCart(buyer.userId());
            var oneItem = redisCartService.addItem(buyer.userId(), skuId, 1);
            assertThatThrownBy(() -> orderService.createOrder(
                    buyer.userId(),
                    "rb-pay0-" + suffix,
                    List.of(new CartCheckoutItem(skuId, 1, oneItem.version())),
                    overCouponId,
                    null))
                    .isInstanceOf(TradeException.class);
            assertThat(userCouponMapper.selectById(overCouponId).getStatus()).isEqualTo(UserCouponStatus.AVAILABLE.name());
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(10);

            // Case C: Two concurrent orders competing for the SAME user coupon -> at most 1 succeeds
            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            AtomicInteger wins = new AtomicInteger();
            AtomicInteger conflicts = new AtomicInteger();
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                final String key = "race-coupon-" + suffix + "-" + i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        orderService.createOrder(
                                buyer.userId(),
                                key,
                                List.of(new CartCheckoutItem(skuId, 1, oneItem.version())),
                                couponId,
                                null);
                        wins.incrementAndGet();
                    } catch (TradeException e) {
                        conflicts.incrementAndGet();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
            pool.shutdownNow();

            assertThat(wins.get()).isEqualTo(1);
            assertThat(conflicts.get()).isEqualTo(1);
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(9);
            assertThat(inventoryService.getInventory(skuId).orElseThrow().reservedQty()).isEqualTo(1);
            assertThat(userCouponMapper.selectById(couponId).getStatus()).isEqualTo(UserCouponStatus.LOCKED.name());
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    @Test
    void expiredOrderReleasesCouponAsAvailableOrExpiredAndAddresslessOrderCannotShip() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc005_adm3_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc005_buy3_" + suffix, "BUYER");

        long skuId = createPublishedProductSku(admin.token(), suffix, 10000L);
        inventoryService.initializeInventory(skuId, 10);

        Instant now = clock.instant();
        // Coupon 1: valid for 2 hours -> after 20 min timeout, released as AVAILABLE
        CouponDtos.CampaignResponse longValidCamp = couponService.createCampaign(new CouponDtos.CreateCampaignRequest(
                "Long Valid", 5000L, 1000L, 5,
                now.minusSeconds(60), now.plusSeconds(3600),
                now.minusSeconds(60), now.plus(Duration.ofHours(2))));
        long longCouponId = couponService.claimCoupon(buyer.userId(), longValidCamp.campaignId()).couponId();

        // Coupon 2: valid for 10 min -> after 20 min timeout, released as EXPIRED
        CouponDtos.CampaignResponse shortValidCamp = couponService.createCampaign(new CouponDtos.CreateCampaignRequest(
                "Short Valid", 5000L, 1000L, 5,
                now.minusSeconds(60), now.plusSeconds(3600),
                now.minusSeconds(60), now.plus(Duration.ofMinutes(10))));
        long shortCouponId = couponService.claimCoupon(buyer.userId(), shortValidCamp.campaignId()).couponId();

        try {
            var item1 = redisCartService.addItem(buyer.userId(), skuId, 1);
            OrderResponse order1 = orderService.createOrder(
                    buyer.userId(), "exp-avail-" + suffix,
                    List.of(new CartCheckoutItem(skuId, 1, item1.version())),
                    longCouponId, null);

            var item2 = redisCartService.addItem(buyer.userId(), skuId, 1);
            OrderResponse order2 = orderService.createOrder(
                    buyer.userId(), "exp-exp-" + suffix,
                    List.of(new CartCheckoutItem(skuId, 1, item2.version())),
                    shortCouponId, null);

            // Legacy V1 request without couponId or addressId -> compatible hash, paid, cannot ship without address
            var item3 = redisCartService.addItem(buyer.userId(), skuId, 1);
            List<CartCheckoutItem> legacyItems = List.of(new CartCheckoutItem(skuId, 1, item3.version()));
            assertThat(OrderRequestHasher.hashRequest(legacyItems, null, null))
                    .isEqualTo(OrderRequestHasher.hashItems(legacyItems));
            OrderResponse legacyOrder = orderService.createOrder(
                    buyer.userId(), "legacy-" + suffix, legacyItems);
            assertThat(legacyOrder.discountAmount()).isZero();
            assertThat(legacyOrder.address()).isNull();

            mockPaymentService.mockPay(buyer.userId(), legacyOrder.orderNo());
            assertThatThrownBy(() -> fulfillmentService.markOrderShipped(legacyOrder.orderNo()))
                    .isInstanceOf(TradeException.class)
                    .hasMessageContaining("without a receiver address snapshot");
            assertThat(orderService.getOrderDetail(buyer.userId(), legacyOrder.orderNo()).status())
                    .isEqualTo(OrderStatus.PAID);

            // Advance 20 minutes -> both pending orders expire
            clock.advance(Duration.ofMinutes(20));

            OrderCloseResult close1 = orderExpiryService.closeExpiredOrder(order1.orderNo());
            assertThat(close1.outcome()).isEqualTo(OrderCloseOutcome.CLOSED);
            // Repeat close is idempotent
            assertThat(orderExpiryService.closeExpiredOrder(order1.orderNo()).outcome())
                    .isEqualTo(OrderCloseOutcome.ALREADY_CLOSED);

            UserCouponEntity releasedLong = userCouponMapper.selectById(longCouponId);
            assertThat(releasedLong.getStatus()).isEqualTo(UserCouponStatus.AVAILABLE.name());
            assertThat(releasedLong.getLockedOrderNo()).isNull();

            OrderCloseResult close2 = orderExpiryService.closeExpiredOrder(order2.orderNo());
            assertThat(close2.outcome()).isEqualTo(OrderCloseOutcome.CLOSED);
            UserCouponEntity releasedShort = userCouponMapper.selectById(shortCouponId);
            assertThat(releasedShort.getStatus()).isEqualTo(UserCouponStatus.EXPIRED.name());
            assertThat(releasedShort.getLockedOrderNo()).isNull();

            // Inventory: 10 initial - 1 paid (legacyOrder) = 9 available, 0 reserved
            InventorySnapshot finalInv = inventoryService.getInventory(skuId).orElseThrow();
            assertThat(finalInv.availableQty()).isEqualTo(9);
            assertThat(finalInv.reservedQty()).isZero();
        } finally {
            redisCartService.clearCart(buyer.userId());
        }
    }

    private long createPublishedProductSku(String adminToken, String suffix, long priceFen) throws Exception {
        MvcResult createRes = mockMvc.perform(post("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "SC005 Item %s",
                                  "description": "Test item",
                                  "skus": [{"skuCode": "SC005-%s", "skuName": "Default", "priceFen": %d}]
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
