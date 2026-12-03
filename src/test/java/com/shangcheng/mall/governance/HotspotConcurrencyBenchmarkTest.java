package com.shangcheng.mall.governance;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.cart.service.RedisCartService;
import com.shangcheng.mall.coupon.domain.CouponException;
import com.shangcheng.mall.coupon.mapper.CouponCampaignMapper;
import com.shangcheng.mall.coupon.service.CouponClaimCoordinator;
import com.shangcheng.mall.governance.config.GovernanceProperties;
import com.shangcheng.mall.governance.domain.ConcurrencyBusyException;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.messaging.config.MessagingProperties;
import com.shangcheng.mall.messaging.mapper.OutboxEventMapper;
import com.shangcheng.mall.messaging.service.OutboxRelayService;
import com.shangcheng.mall.messaging.service.TradeEventConsumerManager;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.order.port.CartCheckoutItem;
import com.shangcheng.mall.order.port.OrderCompletedOutboxCommand;
import com.shangcheng.mall.order.port.OrderOutboxPort;
import com.shangcheng.mall.order.service.OrderApplicationService;
import com.zaxxer.hikari.HikariDataSource;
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
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Reproducible hotspot concurrency benchmark comparing pure MySQL conditional UPDATE (no Redis lock)
 * vs. Redisson distributed lock on hot coupon campaign claims and hot single-SKU order creation.
 *
 * Run with:
 *   MALL_BENCHMARK=true MALL_TEST_DB_URL=jdbc:mysql://127.0.0.1:3306/mall_sc012_test \
 *   ./mvnw -B -Dtest=HotspotConcurrencyBenchmarkTest test
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "MALL_BENCHMARK", matches = "true")
class HotspotConcurrencyBenchmarkTest {

    private static final int THREADS = 24;
    private static final int TOTAL_REQUESTS = 120;
    private static final int HOT_QUOTA = 40;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private GovernanceProperties governanceProperties;

    @Autowired
    private CouponClaimCoordinator couponClaimCoordinator;

    @Autowired
    private CouponCampaignMapper campaignMapper;

    @Autowired
    private InventoryApplicationService inventoryService;

    @Autowired
    private RedisCartService redisCartService;

    @Autowired
    private OrderApplicationService orderApplicationService;

    @Autowired
    private MessagingProperties messagingProperties;

    @Autowired
    private TradeEventConsumerManager consumerManager;

    @Autowired
    private OrderOutboxPort orderOutboxPort;

    @Autowired
    private OutboxEventMapper outboxEventMapper;

    @Autowired
    private OutboxRelayService outboxRelayService;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void benchmarkHotCouponClaimAndHotSkuOrderCreate() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("bench_adm_" + suffix, "ADMIN");

        List<Long> userIds = new ArrayList<>(TOTAL_REQUESTS);
        for (int i = 0; i < TOTAL_REQUESTS; i++) {
            userIds.add(issueToken("bench_u" + i + "_" + suffix, "BUYER").userId());
        }

        governanceProperties.getLock().setWaitTime(Duration.ofSeconds(3));
        governanceProperties.getLock().setLeaseTime(Duration.ofSeconds(5));

        // Warmup JVM & connections
        long warmCamp = createCampaign(admin.token(), "Warm-" + suffix, 2);
        couponClaimCoordinator.claimCoupon(userIds.get(0), warmCamp);

        BenchmarkResult couponNoLock = runCouponBenchmark(admin.token(), "CampNoLock-" + suffix, userIds, false);
        BenchmarkResult couponWithLock = runCouponBenchmark(admin.token(), "CampWithLock-" + suffix, userIds, true);

        BenchmarkResult orderNoLock = runOrderBenchmark(admin.token(), "OrdNoLock-" + suffix, userIds, false);
        BenchmarkResult orderWithLock = runOrderBenchmark(admin.token(), "OrdWithLock-" + suffix, userIds, true);

        System.out.println("\n================ SC-012 HOTSPOT BENCHMARK SUMMARY ================");
        System.out.printf("Config: threads=%d, totalRequests=%d, hotQuota=%d%n", THREADS, TOTAL_REQUESTS, HOT_QUOTA);
        System.out.println("| Scenario | Mode | Wall(ms) | Throughput(req/s) | OK | Errors | P50(ms) | P95(ms) | P99(ms) | InnoDB Lock Waits | InnoDB Lock Time(ms) |");
        System.out.println("| --- | --- | ---: | ---: | ---: | --- | ---: | ---: | ---: | ---: | ---: |");
        printRow(couponNoLock);
        printRow(couponWithLock);
        printRow(orderNoLock);
        printRow(orderWithLock);
        System.out.println("==================================================================\n");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MALL_ROCKETMQ_PROBE", matches = "true")
    void benchmarkHotSkuWhilePointsAndNotificationsDrain() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String prefix = "bench-burst-" + suffix + "-";
        TokenInfo admin = issueToken("bench_mq_admin_" + suffix, "ADMIN");
        List<Long> users = new ArrayList<>(TOTAL_REQUESTS);
        for (int i = 0; i < TOTAL_REQUESTS; i++) {
            long userId = issueToken("bench_mq_" + suffix + "_" + i, "BUYER").userId();
            users.add(userId);
            String id = prefix + i;
            Instant now = Instant.now();
            transactionTemplate.executeWithoutResult(tx -> orderOutboxPort.saveOrderCompleted(
                    new OrderCompletedOutboxCommand(id, id, userId, 1000, now, now)));
            assertThat(outboxRelayService.relaySingle(outboxEventMapper.findByEventId(id), now)).isTrue();
        }

        String pointsGroup = messagingProperties.getPointsConsumerGroup();
        String notificationGroup = messagingProperties.getNotificationConsumerGroup();
        var points = consumerManager.getConsumer(pointsGroup);
        var notifications = consumerManager.getConsumer(notificationGroup);
        var hikari = dataSource.unwrap(HikariDataSource.class);
        var poolStats = hikari.getHikariPoolMXBean();
        var jdbc = new JdbcTemplate(dataSource);
        CountDownLatch ready = new CountDownLatch(1);
        CompletableFuture<Void> startTrade = new CompletableFuture<>();
        BenchmarkResult trade;
        long drainMillis;
        int peakActive = 0;
        int peakWaiting = 0;
        int pointsRemaining;
        int notificationsRemaining;
        try (var worker = Executors.newSingleThreadExecutor()) {
            Future<BenchmarkResult> hotspot = worker.submit(() -> runOrderBenchmark(
                    admin.token(), "OrdMqBurst-" + suffix, users, false, () -> {
                        ready.countDown();
                        startTrade.join();
                    }));
            try {
                assertThat(ready.await(15, TimeUnit.SECONDS)).as("hotspot workers ready").isTrue();
                long started = System.nanoTime();
                long deadline = started + Duration.ofSeconds(30).toNanos();
                points.start();
                notifications.start();
                do {
                    peakActive = Math.max(peakActive, poolStats.getActiveConnections());
                    peakWaiting = Math.max(peakWaiting, poolStats.getThreadsAwaitingConnection());
                    pointsRemaining = TOTAL_REQUESTS - consumedInBurst(jdbc, pointsGroup, prefix);
                    notificationsRemaining = TOTAL_REQUESTS - consumedInBurst(jdbc, notificationGroup, prefix);
                    if (pointsRemaining > 0 && pointsRemaining < TOTAL_REQUESTS
                            && notificationsRemaining > 0 && notificationsRemaining < TOTAL_REQUESTS) {
                        startTrade.complete(null);
                    }
                    if (pointsRemaining == 0 && notificationsRemaining == 0) {
                        break;
                    }
                    Thread.sleep(50);
                } while (System.nanoTime() < deadline);
                drainMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
                assertThat(startTrade.isDone()).as("both consumer groups started draining").isTrue();
                trade = hotspot.get(10, TimeUnit.SECONDS);
            } finally {
                startTrade.complete(null);
                points.stop();
                notifications.stop();
                hotspot.cancel(true);
            }
        }
        printRow(trade);
        System.out.printf("SC013_MQ_BURST perGroup=%d pointsRemaining=%d notificationsRemaining=%d "
                        + "drainMs=%d activePeak=%d maxPool=%d waitingPeak=%d%n",
                TOTAL_REQUESTS, pointsRemaining, notificationsRemaining, drainMillis, peakActive,
                hikari.getMaximumPoolSize(), peakWaiting);
        assertThat(pointsRemaining).isZero();
        assertThat(notificationsRemaining).isZero();
    }

    private static int consumedInBurst(JdbcTemplate jdbc, String group, String prefix) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM mq_consumed_event WHERE consumer_group = ? AND event_id LIKE ?",
                Integer.class, group, prefix + "%");
    }

    private BenchmarkResult runCouponBenchmark(String adminToken, String name, List<Long> userIds, boolean useLock) throws Exception {
        long campId = createCampaign(adminToken, name, HOT_QUOTA);
        governanceProperties.getLock().setCouponClaimEnabled(useLock);

        InnoDbLockStats before = readInnoDbLockStats();
        List<Long> latenciesMs = Collections.synchronizedList(new ArrayList<>(TOTAL_REQUESTS));
        Map<String, AtomicInteger> errorCounts = new ConcurrentHashMap<>();
        AtomicInteger okCount = new AtomicInteger();

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        long startWall = System.nanoTime();
        try {
            List<Future<?>> futures = new ArrayList<>();
            int perThread = TOTAL_REQUESTS / THREADS;
            for (int t = 0; t < THREADS; t++) {
                int from = t * perThread;
                int to = (t == THREADS - 1) ? TOTAL_REQUESTS : from + perThread;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    for (int i = from; i < to; i++) {
                        long uid = userIds.get(i);
                        long reqStart = System.nanoTime();
                        try {
                            couponClaimCoordinator.claimCoupon(uid, campId);
                            okCount.incrementAndGet();
                        } catch (CouponException ce) {
                            errorCounts.computeIfAbsent(ce.getCode(), k -> new AtomicInteger()).incrementAndGet();
                        } catch (ConcurrencyBusyException cbe) {
                            errorCounts.computeIfAbsent("LOCK_BUSY", k -> new AtomicInteger()).incrementAndGet();
                        } catch (Exception ex) {
                            errorCounts.computeIfAbsent(ex.getClass().getSimpleName(), k -> new AtomicInteger()).incrementAndGet();
                        } finally {
                            latenciesMs.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - reqStart));
                        }
                    }
                    return null;
                }));
            }
            ready.await(10, TimeUnit.SECONDS);
            startWall = System.nanoTime();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        long wallMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startWall));
        InnoDbLockStats after = readInnoDbLockStats();

        assertThat(okCount.get()).isEqualTo(HOT_QUOTA);
        assertThat(campaignMapper.selectById(campId).getRemainingCount()).isZero();

        return buildResult("Hot Coupon Claim", useLock ? "Redisson Lock" : "No Lock (MySQL)",
                wallMs, okCount.get(), errorCounts, latenciesMs,
                after.waits() - before.waits(), after.waitTimeMs() - before.waitTimeMs());
    }

    private BenchmarkResult runOrderBenchmark(String adminToken, String name, List<Long> userIds, boolean useLock) throws Exception {
        return runOrderBenchmark(adminToken, name, userIds, useLock, () -> {});
    }

    private BenchmarkResult runOrderBenchmark(String adminToken, String name, List<Long> userIds,
                                              boolean useLock, Runnable onStart) throws Exception {
        long skuId = createPublishedSku(adminToken, name, 2000L);
        inventoryService.initializeInventory(skuId, HOT_QUOTA);
        long[] versions = new long[TOTAL_REQUESTS];
        for (int i = 0; i < TOTAL_REQUESTS; i++) {
            versions[i] = redisCartService.addItem(userIds.get(i), skuId, 1).version();
        }
        governanceProperties.getLock().setOrderCreateEnabled(useLock);

        InnoDbLockStats before = readInnoDbLockStats();
        List<Long> latenciesMs = Collections.synchronizedList(new ArrayList<>(TOTAL_REQUESTS));
        Map<String, AtomicInteger> errorCounts = new ConcurrentHashMap<>();
        AtomicInteger okCount = new AtomicInteger();

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        long startWall = System.nanoTime();
        try {
            List<Future<?>> futures = new ArrayList<>();
            int perThread = TOTAL_REQUESTS / THREADS;
            for (int t = 0; t < THREADS; t++) {
                int from = t * perThread;
                int to = (t == THREADS - 1) ? TOTAL_REQUESTS : from + perThread;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    for (int i = from; i < to; i++) {
                        long uid = userIds.get(i);
                        long ver = versions[i];
                        long reqStart = System.nanoTime();
                        try {
                            orderApplicationService.createOrder(
                                    uid,
                                    "bench-" + name + "-" + i,
                                    List.of(new CartCheckoutItem(skuId, 1, ver)),
                                    null,
                                    null);
                            okCount.incrementAndGet();
                        } catch (TradeException te) {
                            errorCounts.computeIfAbsent(te.getCode(), k -> new AtomicInteger()).incrementAndGet();
                        } catch (ConcurrencyBusyException cbe) {
                            errorCounts.computeIfAbsent("LOCK_BUSY", k -> new AtomicInteger()).incrementAndGet();
                        } catch (Exception ex) {
                            errorCounts.computeIfAbsent(ex.getClass().getSimpleName(), k -> new AtomicInteger()).incrementAndGet();
                        } finally {
                            latenciesMs.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - reqStart));
                        }
                    }
                    return null;
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            onStart.run();
            startWall = System.nanoTime();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            for (Long uid : userIds) {
                redisCartService.clearCart(uid);
            }
        }
        long wallMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startWall));
        InnoDbLockStats after = readInnoDbLockStats();

        assertThat(okCount.get()).isEqualTo(HOT_QUOTA);
        var inv = inventoryService.getInventory(skuId).orElseThrow();
        assertThat(inv.availableQty()).isZero();
        assertThat(inv.reservedQty()).isEqualTo(HOT_QUOTA);

        return buildResult("Hot SKU Order", useLock ? "Redisson Lock" : "No Lock (MySQL)",
                wallMs, okCount.get(), errorCounts, latenciesMs,
                after.waits() - before.waits(), after.waitTimeMs() - before.waitTimeMs());
    }

    private InnoDbLockStats readInnoDbLockStats() throws Exception {
        long waits = 0L;
        long timeMs = 0L;
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SHOW GLOBAL STATUS LIKE 'Innodb_row_lock_%'")) {
            while (rs.next()) {
                String name = rs.getString(1);
                long val = Long.parseLong(rs.getString(2));
                if ("Innodb_row_lock_waits".equals(name)) {
                    waits = val;
                } else if ("Innodb_row_lock_time".equals(name)) {
                    timeMs = val;
                }
            }
        }
        return new InnoDbLockStats(waits, timeMs);
    }

    private static BenchmarkResult buildResult(String scenario,
                                               String mode,
                                               long wallMs,
                                               int ok,
                                               Map<String, AtomicInteger> errorCounts,
                                               List<Long> latenciesMs,
                                               long lockWaits,
                                               long lockTimeMs) {
        List<Long> sorted = new ArrayList<>(latenciesMs);
        Collections.sort(sorted);
        double tps = (TOTAL_REQUESTS * 1000.0d) / wallMs;
        return new BenchmarkResult(
                scenario,
                mode,
                wallMs,
                tps,
                ok,
                errorCounts.toString(),
                percentile(sorted, 0.50),
                percentile(sorted, 0.95),
                percentile(sorted, 0.99),
                lockWaits,
                lockTimeMs);
    }

    private static long percentile(List<Long> sorted, double p) {
        if (sorted.isEmpty()) {
            return 0L;
        }
        int idx = Math.min(sorted.size() - 1, Math.max(0, (int) Math.ceil(sorted.size() * p) - 1));
        return sorted.get(idx);
    }

    private static void printRow(BenchmarkResult r) {
        System.out.printf("| %s | %s | %d | %.1f | %d | %s | %d | %d | %d | %d | %d |%n",
                r.scenario(), r.mode(), r.wallMs(), r.tps(), r.ok(), r.errors(),
                r.p50(), r.p95(), r.p99(), r.lockWaits(), r.lockTimeMs());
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
                                  "name": "Bench Product %s",
                                  "description": "Hot SKU benchmark",
                                  "skus": [{"skuCode": "BENCH-%s", "skuName": "Default", "priceFen": %d}]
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

    private record InnoDbLockStats(long waits, long waitTimeMs) {
    }

    private record BenchmarkResult(
            String scenario,
            String mode,
            long wallMs,
            double tps,
            int ok,
            String errors,
            long p50,
            long p95,
            long p99,
            long lockWaits,
            long lockTimeMs) {
    }
}
