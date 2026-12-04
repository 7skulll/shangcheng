package com.shangcheng.mall.trade;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.inventory.api.InventorySnapshot;
import com.shangcheng.mall.inventory.domain.InsufficientInventoryException;
import com.shangcheng.mall.order.api.ExpiredOrderCursor;
import com.shangcheng.mall.order.api.OrderCloseOutcome;
import com.shangcheng.mall.order.api.OrderCloseResult;
import com.shangcheng.mall.order.api.OrderExpiryService;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.order.port.CartCheckoutItem;
import com.shangcheng.mall.order.port.OrderExpiryOutboxCommand;
import com.shangcheng.mall.order.port.SkuCheckoutSnapshot;
import com.shangcheng.mall.order.service.OrderApplicationService;
import com.shangcheng.mall.order.web.OrderResponse;
import com.shangcheng.mall.payment.service.MockPaymentService;
import com.shangcheng.mall.payment.web.MockPayResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static com.shangcheng.mall.trade.TradeTestDoubles.HeaderCurrentUserProvider.USER_ID_HEADER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TradeTestDoubles.class)
@EnabledIfEnvironmentVariable(named = "MALL_DB_PASSWORD", matches = ".+")
class TradeCoreIntegrationTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-02T06:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private InventoryApplicationService inventoryService;

    @Autowired
    private OrderApplicationService orderService;

    @Autowired
    private OrderExpiryService orderExpiryService;

    @Autowired
    private MockPaymentService mockPaymentService;

    @Autowired
    private TradeTestDoubles.ControllableClock clock;

    @Autowired
    private TradeTestDoubles.StubCatalogSkuReader catalogReader;

    @Autowired
    private TradeTestDoubles.StubCartCheckoutPort cartPort;

    @Autowired
    private TradeTestDoubles.StubOrderOutboxPort outboxPort;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM payment_record");
        jdbcTemplate.execute("DELETE FROM trade_order_item");
        jdbcTemplate.execute("DELETE FROM trade_order");
        jdbcTemplate.execute("DELETE FROM order_cart_consumption");
        jdbcTemplate.execute("DELETE FROM inventory_ledger");
        jdbcTemplate.execute("DELETE FROM sku_inventory");

        clock.clearThreadInstant();
        clock.setInstant(BASE_TIME);
        catalogReader.reset();
        cartPort.reset();
        outboxPort.reset();
    }

    @Test
    void happyPathCheckoutDetailMockPayAndCrossUserRejection() throws Exception {
        catalogReader.put(new SkuCheckoutSnapshot(1001L, "Mechanical Keyboard", "87-Key Red", true, 29900L));
        catalogReader.put(new SkuCheckoutSnapshot(1002L, "Wireless Mouse", "Black", true, 14900L));

        inventoryService.initializeInventory(1001L, 10);
        inventoryService.initializeInventory(1002L, 5);

        cartPort.setSelectedItems(101L, List.of(
                new CartCheckoutItem(1001L, 2, 1L),
                new CartCheckoutItem(1002L, 1, 2L)));

        String requestBody = """
                {
                  "items": [
                    {"skuId": 1002, "quantity": 1, "cartVersion": 2},
                    {"skuId": 1001, "quantity": 2, "cartVersion": 1}
                  ]
                }
                """;

        MvcResult createResult = mockMvc.perform(post("/api/v1/orders")
                        .header(USER_ID_HEADER, "101")
                        .header("Idempotency-Key", "idem-happy-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_PAYMENT"))
                .andExpect(jsonPath("$.currency").value("CNY"))
                .andExpect(jsonPath("$.totalAmount").value(74700))
                .andExpect(jsonPath("$.payAmount").value(74700))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(createResult.getResponse().getContentAsString());
        String orderNo = createdJson.get("orderNo").asText();

        // Inventory reserved
        InventorySnapshot inv1 = inventoryService.getInventory(1001L).orElseThrow();
        InventorySnapshot inv2 = inventoryService.getInventory(1002L).orElseThrow();
        assertEquals(8, inv1.availableQty());
        assertEquals(2, inv1.reservedQty());
        assertEquals(4, inv2.availableQty());
        assertEquals(1, inv2.reservedQty());

        // Outbox written and cart cleared
        assertEquals(1, outboxPort.getSaved().size());
        OrderExpiryOutboxCommand outboxCmd = outboxPort.getSaved().get(0);
        assertEquals(OrderExpiryOutboxCommand.EVENT_TYPE, outboxCmd.eventType());
        assertEquals(orderNo, outboxCmd.orderNo());
        assertEquals(BASE_TIME.plus(Duration.ofMinutes(15)), outboxCmd.expireAt());
        assertTrue(cartPort.getSelectedItems(101L).isEmpty());

        // Owner can view order
        mockMvc.perform(get("/api/v1/orders/" + orderNo)
                        .header(USER_ID_HEADER, "101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderNo").value(orderNo))
                .andExpect(jsonPath("$.items[0].skuId").value(1001))
                .andExpect(jsonPath("$.items[0].productName").value("Mechanical Keyboard"));

        // Another user cannot view or pay the order
        mockMvc.perform(get("/api/v1/orders/" + orderNo)
                        .header(USER_ID_HEADER, "202"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/dev/orders/" + orderNo + "/mock-pay")
                        .header(USER_ID_HEADER, "202"))
                .andExpect(status().isForbidden());

        // Owner mock-pays the order
        MvcResult payResult1 = mockMvc.perform(post("/api/v1/dev/orders/" + orderNo + "/mock-pay")
                        .header(USER_ID_HEADER, "101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderStatus").value("PAID"))
                .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
                .andExpect(jsonPath("$.amount").value(74700))
                .andReturn();
        String paymentNo = objectMapper.readTree(payResult1.getResponse().getContentAsString())
                .get("paymentNo").asText();

        // Repeated mock-pay is idempotent and returns same payment
        mockMvc.perform(post("/api/v1/dev/orders/" + orderNo + "/mock-pay")
                        .header(USER_ID_HEADER, "101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderStatus").value("PAID"))
                .andExpect(jsonPath("$.paymentNo").value(paymentNo));

        // Reserved inventory confirmed (deducted), available unchanged
        InventorySnapshot inv1AfterPay = inventoryService.getInventory(1001L).orElseThrow();
        InventorySnapshot inv2AfterPay = inventoryService.getInventory(1002L).orElseThrow();
        assertEquals(8, inv1AfterPay.availableQty());
        assertEquals(0, inv1AfterPay.reservedQty());
        assertEquals(4, inv2AfterPay.availableQty());
        assertEquals(0, inv2AfterPay.reservedQty());
        assertEquals(1, countRows("payment_record", "order_no = ?", orderNo));
        assertEquals(2, countRows("inventory_ledger", "biz_no = ? AND action_type = 'CONFIRM'", orderNo));
    }

    @Test
    void idempotencyRetryAfterCartClearAndConflictOnDifferentContent() throws Exception {
        catalogReader.put(new SkuCheckoutSnapshot(2001L, "Desk Lamp", "Warm", true, 9900L));
        catalogReader.put(new SkuCheckoutSnapshot(2002L, "USB Hub", "7-Port", true, 5900L));
        inventoryService.initializeInventory(2001L, 10);
        inventoryService.initializeInventory(2002L, 10);

        cartPort.setSelectedItems(101L, List.of(
                new CartCheckoutItem(2001L, 1, 5L),
                new CartCheckoutItem(2002L, 2, 3L)));

        String bodyOrderA = """
                {
                  "items": [
                    {"skuId": 2001, "quantity": 1, "cartVersion": 5},
                    {"skuId": 2002, "quantity": 2, "cartVersion": 3}
                  ]
                }
                """;
        String bodyOrderB = """
                {
                  "items": [
                    {"skuId": 2002, "quantity": 2, "cartVersion": 3},
                    {"skuId": 2001, "quantity": 1, "cartVersion": 5}
                  ]
                }
                """;
        String bodyConflict = """
                {
                  "items": [
                    {"skuId": 2001, "quantity": 2, "cartVersion": 5},
                    {"skuId": 2002, "quantity": 2, "cartVersion": 3}
                  ]
                }
                """;

        MvcResult first = mockMvc.perform(post("/api/v1/orders")
                        .header(USER_ID_HEADER, "101")
                        .header("Idempotency-Key", "idem-retry-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyOrderA))
                .andExpect(status().isOk())
                .andReturn();
        String orderNo = objectMapper.readTree(first.getResponse().getContentAsString()).get("orderNo").asText();

        // Cart is now empty, yet retry with canonical-equivalent item ordering returns original order
        assertTrue(cartPort.getSelectedItems(101L).isEmpty());
        mockMvc.perform(post("/api/v1/orders")
                        .header(USER_ID_HEADER, "101")
                        .header("Idempotency-Key", "idem-retry-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyOrderB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderNo").value(orderNo));

        // Same key with different content returns HTTP 409
        mockMvc.perform(post("/api/v1/orders")
                        .header(USER_ID_HEADER, "101")
                        .header("Idempotency-Key", "idem-retry-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyConflict))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

        // Inventory reserved only once, outbox written only once
        assertEquals(9, inventoryService.getInventory(2001L).orElseThrow().availableQty());
        assertEquals(8, inventoryService.getInventory(2002L).orElseThrow().availableQty());
        assertEquals(1, outboxPort.getSaved().size());
    }

    @Test
    void overlappingRetryReturnsOrderWhenWinnerClearsCartBeforeRead() {
        long userId = 101L;
        long skuId = 2001L;
        String idempotencyKey = "idem-overlap";
        List<CartCheckoutItem> items = List.of(new CartCheckoutItem(skuId, 1, 5L));
        catalogReader.put(new SkuCheckoutSnapshot(skuId, "Desk Lamp", "Warm", true, 9900L));
        inventoryService.initializeInventory(skuId, 10);
        cartPort.setSelectedItems(userId, items);

        cartPort.beforeNextRead(() -> orderService.createOrder(userId, idempotencyKey, items));
        OrderResponse retry = orderService.createOrder(userId, idempotencyKey, items);

        assertEquals(1, countRows("trade_order", "user_id = ?", userId));
        assertEquals(1, countRows("inventory_ledger", "biz_no = ? AND action_type = 'RESERVE'", retry.orderNo()));
        assertEquals(1, outboxPort.getSaved().size());
        assertEquals(retry.orderNo(), outboxPort.getSaved().getFirst().orderNo());
    }

    @Test
    void multiSkuPartialShortageRollsBackEntireOrder() throws Exception {
        catalogReader.put(new SkuCheckoutSnapshot(3001L, "Item A", "Std", true, 1000L));
        catalogReader.put(new SkuCheckoutSnapshot(3002L, "Item B", "Std", true, 2000L));
        inventoryService.initializeInventory(3001L, 10);
        inventoryService.initializeInventory(3002L, 1);

        cartPort.setSelectedItems(101L, List.of(
                new CartCheckoutItem(3001L, 2, 1L),
                new CartCheckoutItem(3002L, 2, 1L)));

        String body = """
                {
                  "items": [
                    {"skuId": 3001, "quantity": 2, "cartVersion": 1},
                    {"skuId": 3002, "quantity": 2, "cartVersion": 1}
                  ]
                }
                """;

        mockMvc.perform(post("/api/v1/orders")
                        .header(USER_ID_HEADER, "101")
                        .header("Idempotency-Key", "idem-shortage-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_INVENTORY"));

        // Entire transaction rolled back: SKU 3001 untouched, no order/items/reserve ledger/outbox
        InventorySnapshot inv1 = inventoryService.getInventory(3001L).orElseThrow();
        InventorySnapshot inv2 = inventoryService.getInventory(3002L).orElseThrow();
        assertEquals(10, inv1.availableQty());
        assertEquals(0, inv1.reservedQty());
        assertEquals(1, inv2.availableQty());
        assertEquals(0, inv2.reservedQty());
        assertEquals(0, countRows("trade_order", "1 = 1"));
        assertEquals(0, countRows("trade_order_item", "1 = 1"));
        assertEquals(0, countRows("order_cart_consumption", "1 = 1"));
        assertEquals(0, countRows("inventory_ledger", "action_type = 'RESERVE'"));
        assertEquals(0, outboxPort.getSaved().size());
        assertEquals(2, cartPort.getSelectedItems(101L).size());
    }

    @Test
    void outboxFailureRollsBackEntireOrderTransaction() {
        catalogReader.put(new SkuCheckoutSnapshot(4001L, "SSD 1TB", "NVMe", true, 49900L));
        inventoryService.initializeInventory(4001L, 5);
        cartPort.setSelectedItems(101L, List.of(new CartCheckoutItem(4001L, 2, 1L)));
        outboxPort.failNextWith(new RuntimeException("Simulated outbox write failure"));

        assertThrows(RuntimeException.class, () -> orderService.createOrder(
                101L, "idem-outbox-fail-1", List.of(new CartCheckoutItem(4001L, 2, 1L))));

        InventorySnapshot inv = inventoryService.getInventory(4001L).orElseThrow();
        assertEquals(5, inv.availableQty());
        assertEquals(0, inv.reservedQty());
        assertEquals(0, countRows("trade_order", "1 = 1"));
        assertEquals(0, countRows("trade_order_item", "1 = 1"));
        assertEquals(0, countRows("order_cart_consumption", "1 = 1"));
        assertEquals(0, countRows("inventory_ledger", "action_type = 'RESERVE'"));
        assertEquals(1, cartPort.getSelectedItems(101L).size());
        OrderResponse retry = orderService.createOrder(
                101L, "idem-outbox-fail-1", List.of(new CartCheckoutItem(4001L, 2, 1L)));
        assertEquals(1, countRows("order_cart_consumption", "user_id = ?", 101L));
        assertEquals(2, inventoryService.getInventory(4001L).orElseThrow().reservedQty());
        assertEquals(retry.orderNo(), outboxPort.getSaved().getFirst().orderNo());
    }

    @Test
    void hundredConcurrentRequestsCompetingForTenInventoryExactlyTenSucceed() throws Exception {
        long skuId = 5001L;
        catalogReader.put(new SkuCheckoutSnapshot(skuId, "Hot Item", "Limited", true, 9900L));
        inventoryService.initializeInventory(skuId, 10);

        int totalRequests = 100;
        for (int i = 0; i < totalRequests; i++) {
            long userId = 1000L + i;
            cartPort.setSelectedItems(userId, List.of(new CartCheckoutItem(skuId, 1, 1L)));
        }

        ExecutorService pool = Executors.newFixedThreadPool(totalRequests);
        CountDownLatch ready = new CountDownLatch(totalRequests);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger insufficient = new AtomicInteger();
        AtomicInteger unexpected = new AtomicInteger();

        List<Future<?>> futures = new ArrayList<>(totalRequests);
        for (int i = 0; i < totalRequests; i++) {
            final long userId = 1000L + i;
            final String idemKey = "idem-conc-" + i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(10, TimeUnit.SECONDS);
                    orderService.createOrder(userId, idemKey, List.of(new CartCheckoutItem(skuId, 1, 1L)));
                    succeeded.incrementAndGet();
                } catch (InsufficientInventoryException e) {
                    insufficient.incrementAndGet();
                } catch (Throwable t) {
                    unexpected.incrementAndGet();
                }
            }));
        }

        assertTrue(ready.await(15, TimeUnit.SECONDS));
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertEquals(0, unexpected.get());
        assertEquals(10, succeeded.get());
        assertEquals(90, insufficient.get());

        InventorySnapshot inv = inventoryService.getInventory(skuId).orElseThrow();
        assertEquals(0, inv.availableQty());
        assertEquals(10, inv.reservedQty());
        assertEquals(10, countRows("trade_order", "status = 'PENDING_PAYMENT'"));
        assertEquals(10, countRows("inventory_ledger", "sku_id = ? AND action_type = 'RESERVE'", skuId));
        assertEquals(10, outboxPort.getSaved().size());
    }

    @Test
    void doubleCloseIdempotencyExpiryScanPaginationAndPayRejectionAfterExpiry() throws Exception {
        catalogReader.put(new SkuCheckoutSnapshot(6001L, "Monitor", "27-inch", true, 129900L));
        inventoryService.initializeInventory(6001L, 10);

        List<String> orderNos = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            clock.setInstant(BASE_TIME.plusSeconds(i * 10L));
            long userId = 200L + i;
            cartPort.setSelectedItems(userId, List.of(new CartCheckoutItem(6001L, 2, 1L)));
            OrderResponse created = orderService.createOrder(
                    userId, "idem-exp-" + i, List.of(new CartCheckoutItem(6001L, 2, 1L)));
            orderNos.add(created.orderNo());
        }

        // Before expiry: close must not close
        clock.setInstant(BASE_TIME.plus(Duration.ofMinutes(14)));
        OrderCloseResult notExpired = orderExpiryService.closeExpiredOrder(orderNos.get(0));
        assertEquals(OrderCloseOutcome.NOT_EXPIRED, notExpired.outcome());
        assertEquals(OrderStatus.PENDING_PAYMENT, notExpired.currentStatus());

        // Advance past all 3 expirations
        Instant scanAt = BASE_TIME.plus(Duration.ofMinutes(20));
        clock.setInstant(scanAt);

        // Paginated scan with page size 2
        List<ExpiredOrderCursor> page1 = orderExpiryService.findExpiredPendingOrders(scanAt, null, null, 2);
        assertEquals(2, page1.size());
        assertEquals(orderNos.get(0), page1.get(0).orderNo());
        assertEquals(orderNos.get(1), page1.get(1).orderNo());

        ExpiredOrderCursor last = page1.get(1);
        List<ExpiredOrderCursor> page2 = orderExpiryService.findExpiredPendingOrders(
                scanAt, last.expireAt(), last.orderNo(), 2);
        assertEquals(1, page2.size());
        assertEquals(orderNos.get(2), page2.get(0).orderNo());

        // Expired pending order cannot be paid even before close job runs
        mockMvc.perform(post("/api/v1/dev/orders/" + orderNos.get(0) + "/mock-pay")
                        .header(USER_ID_HEADER, "200"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_EXPIRED"));

        // First close releases 2 units; second close is idempotent no-op
        OrderCloseResult firstClose = orderExpiryService.closeExpiredOrder(orderNos.get(0));
        assertEquals(OrderCloseOutcome.CLOSED, firstClose.outcome());
        assertEquals(OrderStatus.CLOSED, firstClose.currentStatus());

        OrderCloseResult secondClose = orderExpiryService.closeExpiredOrder(orderNos.get(0));
        assertEquals(OrderCloseOutcome.ALREADY_CLOSED, secondClose.outcome());
        assertEquals(OrderStatus.CLOSED, secondClose.currentStatus());

        InventorySnapshot inv = inventoryService.getInventory(6001L).orElseThrow();
        assertEquals(6, inv.availableQty()); // started 10, 3*2=6 reserved, 2 released -> 6 available, 4 reserved
        assertEquals(4, inv.reservedQty());
        assertEquals(1, countRows("inventory_ledger", "biz_no = ? AND action_type = 'RELEASE'", orderNos.get(0)));

        // Closed order cannot be paid
        mockMvc.perform(post("/api/v1/dev/orders/" + orderNos.get(0) + "/mock-pay")
                        .header(USER_ID_HEADER, "200"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_CLOSED"));
    }

    @Test
    void concurrentMockPayAndCloseRaceArbitratedCleanlyByMysql() throws Exception {
        long skuId = 7001L;
        int rounds = 20;
        catalogReader.put(new SkuCheckoutSnapshot(skuId, "Race Item", "v1", true, 5000L));
        inventoryService.initializeInventory(skuId, rounds);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        int paidWins = 0;
        int closedWins = 0;

        for (int i = 0; i < rounds; i++) {
            long userId = 3000L + i;
            clock.setInstant(BASE_TIME);
            cartPort.setSelectedItems(userId, List.of(new CartCheckoutItem(skuId, 1, 1L)));
            OrderResponse order = orderService.createOrder(
                    userId, "idem-race-" + i, List.of(new CartCheckoutItem(skuId, 1, 1L)));
            String orderNo = order.orderNo();
            Instant expireAt = order.expireAt();

            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);

            Future<Boolean> payFuture = pool.submit(() -> {
                clock.setThreadInstant(expireAt.minusMillis(1));
                try {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    MockPayResponse response = mockPaymentService.mockPay(userId, orderNo);
                    return response.orderStatus() == OrderStatus.PAID;
                } catch (TradeException e) {
                    assertEquals("ORDER_CLOSED", e.getCode());
                    return false;
                } finally {
                    clock.clearThreadInstant();
                }
            });

            Future<OrderCloseOutcome> closeFuture = pool.submit(() -> {
                clock.setThreadInstant(expireAt.plusMillis(1));
                try {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return orderExpiryService.closeExpiredOrder(orderNo).outcome();
                } finally {
                    clock.clearThreadInstant();
                }
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            boolean paid = payFuture.get(15, TimeUnit.SECONDS);
            OrderCloseOutcome closeOutcome = closeFuture.get(15, TimeUnit.SECONDS);

            if (paid) {
                paidWins++;
                assertEquals(OrderCloseOutcome.ALREADY_PAID, closeOutcome);
                assertEquals(1, countRows("payment_record", "order_no = ?", orderNo));
                assertEquals(1, countRows("inventory_ledger", "biz_no = ? AND action_type = 'CONFIRM'", orderNo));
                assertEquals(0, countRows("inventory_ledger", "biz_no = ? AND action_type = 'RELEASE'", orderNo));
            } else {
                closedWins++;
                assertEquals(OrderCloseOutcome.CLOSED, closeOutcome);
                assertEquals(0, countRows("payment_record", "order_no = ?", orderNo));
                assertEquals(0, countRows("inventory_ledger", "biz_no = ? AND action_type = 'CONFIRM'", orderNo));
                assertEquals(1, countRows("inventory_ledger", "biz_no = ? AND action_type = 'RELEASE'", orderNo));
            }
        }
        pool.shutdownNow();

        assertEquals(rounds, paidWins + closedWins);
        InventorySnapshot finalInv = inventoryService.getInventory(skuId).orElseThrow();
        assertEquals(0, finalInv.reservedQty());
        assertEquals(closedWins, finalInv.availableQty());
    }

    @Test
    void cartMismatchAndUnsellableSkuRejectedWithConflict() throws Exception {
        catalogReader.put(new SkuCheckoutSnapshot(8001L, "Active Item", "v1", true, 1000L));
        catalogReader.put(new SkuCheckoutSnapshot(8002L, "Offline Item", "v1", false, 1000L));
        inventoryService.initializeInventory(8001L, 10);
        inventoryService.initializeInventory(8002L, 10);

        // Cart has version 2, request sends stale version 1 -> 409 CART_MISMATCH
        cartPort.setSelectedItems(501L, List.of(new CartCheckoutItem(8001L, 1, 2L)));
        mockMvc.perform(post("/api/v1/orders")
                        .header(USER_ID_HEADER, "501")
                        .header("Idempotency-Key", "idem-cart-stale")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"skuId\":8001,\"quantity\":1,\"cartVersion\":1}]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CART_MISMATCH"));

        // Unsellable SKU -> 409 SKU_UNAVAILABLE
        cartPort.setSelectedItems(502L, List.of(new CartCheckoutItem(8002L, 1, 1L)));
        mockMvc.perform(post("/api/v1/orders")
                        .header(USER_ID_HEADER, "502")
                        .header("Idempotency-Key", "idem-sku-offline")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"skuId\":8002,\"quantity\":1,\"cartVersion\":1}]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SKU_UNAVAILABLE"));

        // Missing SKU -> 409 SKU_UNAVAILABLE
        cartPort.setSelectedItems(503L, List.of(new CartCheckoutItem(8999L, 1, 1L)));
        mockMvc.perform(post("/api/v1/orders")
                        .header(USER_ID_HEADER, "503")
                        .header("Idempotency-Key", "idem-sku-missing")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"skuId\":8999,\"quantity\":1,\"cartVersion\":1}]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SKU_UNAVAILABLE"));

        assertEquals(0, countRows("trade_order", "1 = 1"));
    }

    private int countRows(String table, String whereClause, Object... args) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + whereClause, Integer.class, args);
        assertNotNull(count);
        return count;
    }
}
