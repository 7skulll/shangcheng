package com.shangcheng.mall.governance;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.cart.service.RedisCartService;
import com.shangcheng.mall.coupon.mapper.CouponCampaignMapper;
import com.shangcheng.mall.coupon.mapper.UserCouponMapper;
import com.shangcheng.mall.coupon.service.CouponClaimCoordinator;
import com.shangcheng.mall.governance.config.GovernanceProperties;
import com.shangcheng.mall.governance.lock.DistributedLockExecutor;
import com.shangcheng.mall.governance.lock.LockLifecycleListener;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.order.service.OrderApplicationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "MALL_DB_PASSWORD", matches = ".+")
class RateLimitAndLockIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private GovernanceProperties governanceProperties;

    @Autowired
    private DistributedLockExecutor lockExecutor;

    @Autowired
    private RedissonClient redissonClient;

    @Autowired
    private InventoryApplicationService inventoryService;

    @Autowired
    private RedisCartService redisCartService;

    @Autowired
    private CouponCampaignMapper campaignMapper;

    @Autowired
    private UserCouponMapper userCouponMapper;

    @Autowired
    private CouponClaimCoordinator couponClaimCoordinator;

    @Autowired
    private OrderApplicationService orderApplicationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private String originalRateLimitPrefix;
    private boolean originalRateLimitEnabled;
    private Duration originalOrderWindow;
    private int originalOrderUserLimit;
    private int originalOrderIpLimit;
    private int originalOrderResourceLimit;
    private Duration originalCouponWindow;
    private int originalCouponUserLimit;
    private int originalCouponIpLimit;
    private int originalCouponResourceLimit;
    private boolean originalCouponLockEnabled;
    private boolean originalOrderLockEnabled;
    private Duration originalLockWaitTime;
    private Duration originalLockLeaseTime;

    @BeforeEach
    void captureDefaults() {
        var rl = governanceProperties.getRateLimit();
        originalRateLimitPrefix = rl.getKeyPrefix();
        originalRateLimitEnabled = rl.isEnabled();
        originalOrderWindow = rl.getOrderCreate().getWindow();
        originalOrderUserLimit = rl.getOrderCreate().getUserLimit();
        originalOrderIpLimit = rl.getOrderCreate().getIpLimit();
        originalOrderResourceLimit = rl.getOrderCreate().getResourceLimit();
        originalCouponWindow = rl.getCouponClaim().getWindow();
        originalCouponUserLimit = rl.getCouponClaim().getUserLimit();
        originalCouponIpLimit = rl.getCouponClaim().getIpLimit();
        originalCouponResourceLimit = rl.getCouponClaim().getResourceLimit();

        var lock = governanceProperties.getLock();
        originalCouponLockEnabled = lock.isCouponClaimEnabled();
        originalOrderLockEnabled = lock.isOrderCreateEnabled();
        originalLockWaitTime = lock.getWaitTime();
        originalLockLeaseTime = lock.getLeaseTime();

        rl.setKeyPrefix("mall:test:sc012:" + UUID.randomUUID().toString().substring(0, 8) + ":");
        lockExecutor.setLifecycleListener(null);
    }

    @AfterEach
    void restoreDefaults() {
        var rl = governanceProperties.getRateLimit();
        rl.setKeyPrefix(originalRateLimitPrefix);
        rl.setEnabled(originalRateLimitEnabled);
        rl.getOrderCreate().setWindow(originalOrderWindow);
        rl.getOrderCreate().setUserLimit(originalOrderUserLimit);
        rl.getOrderCreate().setIpLimit(originalOrderIpLimit);
        rl.getOrderCreate().setResourceLimit(originalOrderResourceLimit);
        rl.getCouponClaim().setWindow(originalCouponWindow);
        rl.getCouponClaim().setUserLimit(originalCouponUserLimit);
        rl.getCouponClaim().setIpLimit(originalCouponIpLimit);
        rl.getCouponClaim().setResourceLimit(originalCouponResourceLimit);

        var lock = governanceProperties.getLock();
        lock.setCouponClaimEnabled(originalCouponLockEnabled);
        lock.setOrderCreateEnabled(originalOrderLockEnabled);
        lock.setWaitTime(originalLockWaitTime);
        lock.setLeaseTime(originalLockLeaseTime);
        lockExecutor.setLifecycleListener(null);
    }

    @Test
    void orderCreateMultiDimensionSlidingWindowRateLimitAndRecoveryWithoutTouchingDb() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc012_rl_adm_" + suffix, "ADMIN");
        TokenInfo b1 = issueToken("sc012_rl_b1_" + suffix, "BUYER");
        TokenInfo b2 = issueToken("sc012_rl_b2_" + suffix, "BUYER");
        TokenInfo b3 = issueToken("sc012_rl_b3_" + suffix, "BUYER");
        TokenInfo b4 = issueToken("sc012_rl_b4_" + suffix, "BUYER");

        long skuId = createPublishedSku(admin.token(), suffix, 1000L);
        inventoryService.initializeInventory(skuId, 20);

        var orderRule = governanceProperties.getRateLimit().getOrderCreate();
        orderRule.setWindow(Duration.ofMillis(1500));
        orderRule.setUserLimit(2);
        orderRule.setIpLimit(4);
        orderRule.setResourceLimit(6);

        try {
            // User dimension: b1 from IP1 succeeds twice, 3rd blocked with 429 & Retry-After without deducting inventory
            placeOrder(b1, skuId, "10.0.0.1", "res-" + suffix, "rl-b1-1-" + suffix).andExpect(status().isOk());
            placeOrder(b1, skuId, "10.0.0.1", "res-" + suffix, "rl-b1-2-" + suffix).andExpect(status().isOk());
            int availBeforeReject = inventoryService.getInventory(skuId).orElseThrow().availableQty();
            assertThat(availBeforeReject).isEqualTo(18);

            placeOrder(b1, skuId, "10.0.0.1", "res-" + suffix, "rl-b1-3-" + suffix)
                    .andExpect(status().isTooManyRequests())
                    .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                    .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                    .andExpect(jsonPath("$.dimension").value("user"));
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(18);

            // IP dimension: b2 from same IP1 succeeds twice (total IP1 = 4, rejected request did not pollute IP bucket)
            placeOrder(b2, skuId, "10.0.0.1", "res-" + suffix, "rl-b2-1-" + suffix).andExpect(status().isOk());
            placeOrder(b2, skuId, "10.0.0.1", "res-" + suffix, "rl-b2-2-" + suffix).andExpect(status().isOk());
            // b3 from same IP1 blocked by IP dimension
            placeOrder(b3, skuId, "10.0.0.1", "res-" + suffix, "rl-b3-ip-" + suffix)
                    .andExpect(status().isTooManyRequests())
                    .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                    .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                    .andExpect(jsonPath("$.dimension").value("ip"));

            // Resource dimension: b3 from IP2 succeeds twice (total resource = 6)
            placeOrder(b3, skuId, "10.0.0.2", "res-" + suffix, "rl-b3-1-" + suffix).andExpect(status().isOk());
            placeOrder(b3, skuId, "10.0.0.2", "res-" + suffix, "rl-b3-2-" + suffix).andExpect(status().isOk());
            // b4 from IP3 blocked by resource dimension
            placeOrder(b4, skuId, "10.0.0.3", "res-" + suffix, "rl-b4-res-" + suffix)
                    .andExpect(status().isTooManyRequests())
                    .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                    .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                    .andExpect(jsonPath("$.dimension").value("resource"));
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(14);

            // Wait for sliding window to expire -> b1 from IP1 recovers and succeeds
            Thread.sleep(1650L);
            placeOrder(b1, skuId, "10.0.0.1", "res-" + suffix, "rl-b1-rec-" + suffix).andExpect(status().isOk());
            assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(13);
        } finally {
            redisCartService.clearCart(b1.userId());
            redisCartService.clearCart(b2.userId());
            redisCartService.clearCart(b3.userId());
            redisCartService.clearCart(b4.userId());
        }
    }

    @Test
    void couponClaimResourceRateLimitRejectsWith429WithoutTouchingDb() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc012_crl_adm_" + suffix, "ADMIN");
        TokenInfo b1 = issueToken("sc012_crl_b1_" + suffix, "BUYER");
        TokenInfo b2 = issueToken("sc012_crl_b2_" + suffix, "BUYER");
        TokenInfo b3 = issueToken("sc012_crl_b3_" + suffix, "BUYER");

        long campA = createCampaign(admin.token(), "CampA-" + suffix, 5);
        long campB = createCampaign(admin.token(), "CampB-" + suffix, 5);

        var couponRule = governanceProperties.getRateLimit().getCouponClaim();
        couponRule.setWindow(Duration.ofSeconds(10));
        couponRule.setUserLimit(10);
        couponRule.setIpLimit(10);
        couponRule.setResourceLimit(2);

        mockMvc.perform(post("/api/v1/coupons/campaigns/{id}/claim", campA)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + b1.token())
                        .with(request -> {
                            request.setRemoteAddr("10.1.0.1");
                            return request;
                        }))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/coupons/campaigns/{id}/claim", campA)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + b2.token())
                        .with(request -> {
                            request.setRemoteAddr("10.1.0.2");
                            return request;
                        }))
                .andExpect(status().isCreated());

        // 3rd request on campA hits resource limit (2) -> 429 and remainingCount stays 3
        mockMvc.perform(post("/api/v1/coupons/campaigns/{id}/claim", campA)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + b3.token())
                        .with(request -> {
                            request.setRemoteAddr("10.1.0.3");
                            return request;
                        }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.dimension").value("resource"));
        assertThat(campaignMapper.selectById(campA).getRemainingCount()).isEqualTo(3);

        // Different campaign resource (campB) is unaffected
        mockMvc.perform(post("/api/v1/coupons/campaigns/{id}/claim", campB)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + b3.token())
                        .with(request -> {
                            request.setRemoteAddr("10.1.0.3");
                            return request;
                        }))
                .andExpect(status().isCreated());
    }

    @Test
    void distributedLockAlwaysCommitsTransactionBeforeUnlockingAndRejectsInsideTransaction() {
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        lockExecutor.setLifecycleListener(new LockLifecycleListener() {
            @Override
            public void onLockAcquired(String lockKey) {
                events.add("LOCK_ACQUIRED");
            }

            @Override
            public void onLockReleased(String lockKey, boolean heldAtRelease) {
                events.add("LOCK_RELEASED:held=" + heldAtRelease);
            }
        });

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        lockExecutor.executeWithLock("tx-order-test-" + UUID.randomUUID(), true, () -> {
            txTemplate.executeWithoutResult(status -> {
                events.add("TX_BODY");
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        events.add("TX_AFTER_COMMIT");
                    }
                });
            });
            return "OK";
        });

        assertThat(events).containsExactly(
                "LOCK_ACQUIRED",
                "TX_BODY",
                "TX_AFTER_COMMIT",
                "LOCK_RELEASED:held=true");

        // Invoking DistributedLockExecutor inside an active transaction must fail fast
        assertThatThrownBy(() -> txTemplate.executeWithoutResult(status ->
                lockExecutor.executeWithLock("illegal-inside-tx", true, () -> "FAIL")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OUTSIDE @Transactional");
    }

    @Test
    void lockTimeoutReturns429LockBusy() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc012_lt_adm_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc012_lt_buy_" + suffix, "BUYER");
        long campId = createCampaign(admin.token(), "LockTimeout-" + suffix, 5);

        governanceProperties.getLock().setCouponClaimEnabled(true);
        governanceProperties.getLock().setWaitTime(Duration.ofMillis(100));

        String fullLockKey = governanceProperties.getLock().getKeyPrefix() + "coupon:claim:" + campId;
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder = new Thread(() -> {
            RLock rLock = redissonClient.getLock(fullLockKey);
            rLock.lock(5, TimeUnit.SECONDS);
            try {
                locked.countDown();
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                if (rLock.isHeldByCurrentThread()) {
                    rLock.unlock();
                }
            }
        });
        holder.start();
        try {
            assertThat(locked.await(3, TimeUnit.SECONDS)).isTrue();
            mockMvc.perform(post("/api/v1/coupons/campaigns/{id}/claim", campId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token()))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                    .andExpect(jsonPath("$.code").value("LOCK_BUSY"));
            assertThat(campaignMapper.selectById(campId).getRemainingCount()).isEqualTo(5);
        } finally {
            release.countDown();
            holder.join(3000L);
        }
    }

    @Test
    void prematureLockExpiryAndConcurrentPenetrationStillGuaranteeZeroOverIssueAndZeroOversell() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc012_pen_adm_" + suffix, "ADMIN");

        // Short leaseTime (80ms) to allow premature lock expiry / concurrent DB penetration
        governanceProperties.getLock().setCouponClaimEnabled(true);
        governanceProperties.getLock().setOrderCreateEnabled(true);
        governanceProperties.getLock().setWaitTime(Duration.ofSeconds(3));
        governanceProperties.getLock().setLeaseTime(Duration.ofMillis(80));

        // Part A: 12 distinct users + duplicate claims from user 0 contending for 5 coupons
        long campId = createCampaign(admin.token(), "PenCamp-" + suffix, 5);
        List<TokenInfo> buyers = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            buyers.add(issueToken("sc012_pen_u" + i + "_" + suffix, "BUYER"));
        }

        ExecutorService pool = Executors.newFixedThreadPool(14);
        try {
            CountDownLatch start = new CountDownLatch(1);
            AtomicInteger claimSuccess = new AtomicInteger();
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                long uid = buyers.get(i).userId();
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        couponClaimCoordinator.claimCoupon(uid, campId);
                        claimSuccess.incrementAndGet();
                    } catch (RuntimeException ignored) {
                    }
                    return null;
                }));
            }
            // Also 2 duplicate concurrent attempts for buyer[0]
            for (int dup = 0; dup < 2; dup++) {
                long uid = buyers.get(0).userId();
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        couponClaimCoordinator.claimCoupon(uid, campId);
                        claimSuccess.incrementAndGet();
                    } catch (RuntimeException ignored) {
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }

            assertThat(claimSuccess.get()).isEqualTo(5);
            assertThat(campaignMapper.selectById(campId).getRemainingCount()).isZero();
            long user0Coupons = userCouponMapper.findByUserIdOrderByIdDesc(buyers.get(0).userId()).stream()
                    .filter(c -> c.getCampaignId().equals(campId))
                    .count();
            assertThat(user0Coupons).isLessThanOrEqualTo(1L);

            // Part B: 12 concurrent buyers contending for 5 units of one SKU with short lock lease
            long skuId = createPublishedSku(admin.token(), "pen-" + suffix, 1000L);
            inventoryService.initializeInventory(skuId, 5);
            long[] cartVersions = new long[12];
            for (int i = 0; i < 12; i++) {
                cartVersions[i] = redisCartService.addItem(buyers.get(i).userId(), skuId, 1).version();
            }

            CountDownLatch orderStart = new CountDownLatch(1);
            AtomicInteger orderSuccess = new AtomicInteger();
            List<Future<?>> orderFutures = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                int idx = i;
                long uid = buyers.get(idx).userId();
                long version = cartVersions[idx];
                orderFutures.add(pool.submit(() -> {
                    orderStart.await();
                    try {
                        orderApplicationService.createOrder(
                                uid,
                                "pen-ord-" + idx + "-" + suffix,
                                List.of(new com.shangcheng.mall.order.port.CartCheckoutItem(skuId, 1, version)),
                                null,
                                null);
                        orderSuccess.incrementAndGet();
                    } catch (RuntimeException ignored) {
                    }
                    return null;
                }));
            }
            orderStart.countDown();
            for (Future<?> f : orderFutures) {
                f.get(15, TimeUnit.SECONDS);
            }

            assertThat(orderSuccess.get()).isEqualTo(5);
            var inv = inventoryService.getInventory(skuId).orElseThrow();
            assertThat(inv.availableQty()).isZero();
            assertThat(inv.reservedQty()).isEqualTo(5);
        } finally {
            pool.shutdownNow();
            for (TokenInfo b : buyers) {
                redisCartService.clearCart(b.userId());
            }
        }
    }

    @Test
    void orderResourceQuotaUsesServerResourceAcrossRequests() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc012_res_admin_" + suffix, "ADMIN");
        TokenInfo first = issueToken("sc012_res_first_" + suffix, "BUYER");
        TokenInfo second = issueToken("sc012_res_second_" + suffix, "BUYER");
        long skuId = createPublishedSku(admin.token(), suffix, 1000L);
        inventoryService.initializeInventory(skuId, 3);
        var orderRule = governanceProperties.getRateLimit().getOrderCreate();
        orderRule.setWindow(Duration.ofSeconds(30));
        orderRule.setUserLimit(0);
        orderRule.setIpLimit(0);
        orderRule.setResourceLimit(1);

        placeOrder(first, skuId, "192.0.2.11", "checkout-a", "resource-first-" + suffix)
                .andExpect(status().isOk());
        placeOrder(second, skuId, "192.0.2.12", "checkout-b", "resource-second-" + suffix)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.dimension").value("resource"));
        assertThat(inventoryService.getInventory(skuId).orElseThrow().availableQty()).isEqualTo(2);
    }

    @Test
    void directRequestsShareIpQuotaRegardlessOfUntrustedForwardingHeaders() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc012_ip_admin_" + suffix, "ADMIN");
        TokenInfo first = issueToken("sc012_ip_first_" + suffix, "BUYER");
        TokenInfo second = issueToken("sc012_ip_second_" + suffix, "BUYER");
        long campaign = createCampaign(admin.token(), "Ip-" + suffix, 3);
        var couponRule = governanceProperties.getRateLimit().getCouponClaim();
        couponRule.setWindow(Duration.ofSeconds(30));
        couponRule.setUserLimit(0);
        couponRule.setIpLimit(1);
        couponRule.setResourceLimit(0);

        mockMvc.perform(post("/api/v1/coupons/campaigns/{id}/claim", campaign)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + first.token())
                        .header("X-Forwarded-For", "192.0.2.11"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/coupons/campaigns/{id}/claim", campaign)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + second.token())
                        .header("X-Forwarded-For", "192.0.2.12"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.dimension").value("ip"));
        assertThat(campaignMapper.selectById(campaign).getRemainingCount()).isEqualTo(2);
    }

    @Test
    void equivalentCampaignIdsShareOneResourceQuota() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc012_id_admin_" + suffix, "ADMIN");
        TokenInfo first = issueToken("sc012_id_first_" + suffix, "BUYER");
        TokenInfo second = issueToken("sc012_id_second_" + suffix, "BUYER");
        long campaign = createCampaign(admin.token(), "Id-" + suffix, 3);
        var couponRule = governanceProperties.getRateLimit().getCouponClaim();
        couponRule.setWindow(Duration.ofSeconds(30));
        couponRule.setUserLimit(0);
        couponRule.setIpLimit(0);
        couponRule.setResourceLimit(1);

        mockMvc.perform(post("/api/v1/coupons/campaigns/{id}/claim", campaign)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + first.token()))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/coupons/campaigns/{id}/claim", "0" + campaign)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + second.token()))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.dimension").value("resource"));
        assertThat(campaignMapper.selectById(campaign).getRemainingCount()).isEqualTo(2);
    }

    @Test
    void concurrentOrderRetryAfterRealLeaseExpiryReservesInventoryOnce() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("sc012_exp_admin_" + suffix, "ADMIN");
        TokenInfo buyer = issueToken("sc012_exp_buyer_" + suffix, "BUYER");
        long skuId = createPublishedSku(admin.token(), suffix, 1000L);
        inventoryService.initializeInventory(skuId, 1);
        long version = redisCartService.addItem(buyer.userId(), skuId, 1).version();
        governanceProperties.getLock().setOrderCreateEnabled(true);
        governanceProperties.getLock().setWaitTime(Duration.ofSeconds(3));
        governanceProperties.getLock().setLeaseTime(Duration.ofMillis(300));

        CountDownLatch firstAcquired = new CountDownLatch(1);
        CountDownLatch continueFirst = new CountDownLatch(1);
        AtomicInteger acquisitions = new AtomicInteger();
        List<Boolean> heldOnRelease = Collections.synchronizedList(new ArrayList<>());
        lockExecutor.setLifecycleListener(new LockLifecycleListener() {
            @Override
            public void onLockAcquired(String lockKey) {
                if (acquisitions.incrementAndGet() != 1) {
                    return;
                }
                firstAcquired.countDown();
                try {
                    assertThat(continueFirst.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(ex);
                }
            }

            @Override
            public void onLockReleased(String lockKey, boolean heldAtRelease) {
                heldOnRelease.add(heldAtRelease);
            }
        });

        Callable<MvcResult> createOrder = () -> mockMvc.perform(post("/api/v1/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                        .header("Idempotency-Key", "lease-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items":[{"skuId":%d,"quantity":1,"cartVersion":%d}]}
                                """.formatted(skuId, version)))
                .andExpect(status().isOk()).andReturn();

        try (var pool = Executors.newFixedThreadPool(2)) {
            try {
                var first = pool.submit(createOrder);
                assertThat(firstAcquired.await(5, TimeUnit.SECONDS)).isTrue();
                var second = pool.submit(createOrder).get(6, TimeUnit.SECONDS);
                assertThat(first.isDone()).isFalse();
                continueFirst.countDown();
                var original = first.get(6, TimeUnit.SECONDS);
                String originalOrder = objectMapper.readTree(original.getResponse().getContentAsString())
                        .path("orderNo").asText();
                String retriedOrder = objectMapper.readTree(second.getResponse().getContentAsString())
                        .path("orderNo").asText();
                assertThat(originalOrder).isNotBlank().isEqualTo(retriedOrder);
                assertThat(acquisitions).hasValue(2);
                assertThat(heldOnRelease).contains(false);
                var inventory = inventoryService.getInventory(skuId).orElseThrow();
                assertThat(inventory.availableQty()).isZero();
                assertThat(inventory.reservedQty()).isEqualTo(1);
            } finally {
                continueFirst.countDown();
            }
        }
    }

    private org.springframework.test.web.servlet.ResultActions placeOrder(
            TokenInfo buyer, long skuId, String ip, String resource, String idemKey) throws Exception {
        redisCartService.clearCart(buyer.userId());
        var cartItem = redisCartService.addItem(buyer.userId(), skuId, 1);
        return mockMvc.perform(post("/api/v1/orders")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer.token())
                .header("Idempotency-Key", idemKey)
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })
                .header("X-RateLimit-Resource", resource)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"items":[{"skuId":%d,"quantity":1,"cartVersion":%d}]}
                        """.formatted(skuId, cartItem.version())));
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
                                  "name": "SC012 Product %s",
                                  "description": "Rate limit and lock test product",
                                  "skus": [{"skuCode": "SC012-%s", "skuName": "Default", "priceFen": %d}]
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
                                  "minSpendFen": 1000,
                                  "discountFen": 200,
                                  "totalCount": %d,
                                  "claimStartAt": "%s",
                                  "claimEndAt": "%s",
                                  "validFrom": "%s",
                                  "validUntil": "%s"
                                }
                                """.formatted(
                                name,
                                totalCount,
                                now.minusSeconds(60),
                                now.plusSeconds(3600),
                                now.minusSeconds(60),
                                now.plusSeconds(7200))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("campaignId").asLong();
    }

    private record TokenInfo(long userId, String token) {
    }
}
