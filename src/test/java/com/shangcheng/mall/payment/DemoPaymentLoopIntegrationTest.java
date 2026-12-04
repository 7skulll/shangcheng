package com.shangcheng.mall.payment;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.order.domain.OrderStatus;
import com.shangcheng.mall.order.domain.RefundStatus;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.payment.channel.TestPaymentChannel;
import org.junit.jupiter.api.BeforeEach;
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
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "MALL_DB_PASSWORD", matches = ".+")
class DemoPaymentLoopIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TestPaymentChannel testPaymentChannel;

    @Autowired
    private TradeOrderMapper orderMapper;

    @BeforeEach
    void setUp() {
        testPaymentChannel.reset();
    }

    @Test
    void fullDemoLoopCoversCashierCallbackRefundAndAutoBillFetch() throws Exception {
        String adminToken = obtainToken("demo-admin-" + shortId(), "ADMIN");
        String buyerToken = obtainToken("demo-buyer-" + shortId(), "BUYER");
        long skuId = createPublishedSkuWithInventory(adminToken, 8800L, 10);

        // 1. Place order and initiate standard payment
        String orderNo = placeOrder(buyerToken, skuId, 1);
        JsonNode payInit = initiatePayment(buyerToken, orderNo);
        String paymentNo = payInit.get("paymentNo").asText();
        String payUrl = payInit.get("payUrl").asText();
        assertThat(payUrl).isEqualTo("/api/v1/dev/payments/" + paymentNo + "/cashier");

        // 2. Cashier HTML page renders order and payment info
        mockMvc.perform(get(payUrl))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString(paymentNo)))
                .andExpect(content().string(containsString(orderNo)));

        // 3. Demo confirm triggers signed callback -> order transitions to PAID
        mockMvc.perform(post("/api/v1/dev/payments/{paymentNo}/confirm", paymentNo)
                        .param("sendCallback", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channel").value("TEST_PAY"))
                .andExpect(jsonPath("$.callbackSent").value(true))
                .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
                .andExpect(jsonPath("$.orderStatus").value("PAID"));

        TradeOrderEntity paidOrder = orderMapper.findByOrderNo(orderNo);
        assertThat(paidOrder.getStatus()).isEqualTo(OrderStatus.PAID.name());

        // 4. Buyer applies refund-only aftersale, admin approves, admin executes demo channel refund
        String aftersaleNo = applyAndApproveRefundOnly(buyerToken, adminToken, orderNo);
        mockMvc.perform(post("/api/v1/dev/payments/refunds/{aftersaleNo}", aftersaleNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recordStatus").value("SUCCEEDED"))
                .andExpect(jsonPath("$.orderRefundStatus").value("REFUNDED"));

        TradeOrderEntity refundedOrder = orderMapper.findByOrderNo(orderNo);
        assertThat(refundedOrder.getRefundStatus()).isEqualTo(RefundStatus.REFUNDED.name());

        // 5. Admin fetches bill directly from TEST_PAY ChannelBillReaderPort and reconciles
        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        mockMvc.perform(post("/api/v1/admin/reconciliation/batches/fetch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "channel": "TEST_PAY",
                                  "merchantId": "MCH_TEST_001",
                                  "billDate": "%s",
                                  "currency": "CNY"
                                }
                                """.formatted(todayUtc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channel").value("TEST_PAY"))
                .andExpect(jsonPath("$.totalBillRecords").value(2))
                .andExpect(jsonPath("$.matchedCount").value(org.hamcrest.Matchers.greaterThanOrEqualTo(2)));
    }

    @Test
    void demoConfirmWithoutCallbackCanBeVerifiedByActiveQuery() throws Exception {
        String adminToken = obtainToken("demo-q-admin-" + shortId(), "ADMIN");
        String buyerToken = obtainToken("demo-q-buyer-" + shortId(), "BUYER");
        long skuId = createPublishedSkuWithInventory(adminToken, 4500L, 10);

        String orderNo = placeOrder(buyerToken, skuId, 1);
        JsonNode payInit = initiatePayment(buyerToken, orderNo);
        String paymentNo = payInit.get("paymentNo").asText();

        // Mark paid at demo channel side without delivering callback (simulates dropped webhook)
        mockMvc.perform(post("/api/v1/dev/payments/{paymentNo}/confirm", paymentNo)
                        .param("sendCallback", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channelOutcome").value("SUCCEEDED"))
                .andExpect(jsonPath("$.callbackSent").value(false))
                .andExpect(jsonPath("$.paymentStatus").value("PENDING"))
                .andExpect(jsonPath("$.orderStatus").value("PENDING_PAYMENT"));

        // Standard buyer query actively checks channel and reconciles to PAID
        mockMvc.perform(get("/api/v1/orders/{orderNo}/payment", orderNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
                .andExpect(jsonPath("$.orderStatus").value("PAID"));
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
                  "name": "Demo Product %s",
                  "description": "Demo payment loop",
                  "skus": [{"skuCode": "DEMO-%s", "skuName": "Default", "priceFen": %d}]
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
                                {"orderNo":"%s","type":"REFUND_ONLY","reason":"Demo refund loop"}
                                """.formatted(orderNo)))
                .andExpect(status().isCreated())
                .andReturn();
        String aftersaleNo = objectMapper.readTree(applyRes.getResponse().getContentAsString())
                .get("aftersaleNo").asText();
        mockMvc.perform(post("/api/v1/admin/aftersales/{no}/approve", aftersaleNo)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Approved for demo\"}"))
                .andExpect(status().isOk());
        return aftersaleNo;
    }

    private static String shortId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }
}
