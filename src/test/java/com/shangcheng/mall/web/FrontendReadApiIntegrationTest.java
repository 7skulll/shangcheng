package com.shangcheng.mall.web;

import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "MALL_DB_PASSWORD", matches = ".+")
class FrontendReadApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void readEndpointsCoverBuyerOrdersAdminOrdersAdminProductsAndInventory() throws Exception {
        String adminToken = obtainToken("fe0-admin-" + shortId(), "ADMIN");
        String buyerToken = obtainToken("fe0-buyer-" + shortId(), "BUYER");
        String otherBuyerToken = obtainToken("fe0-other-" + shortId(), "BUYER");

        // 1. Admin creates a DRAFT product -> visible in admin list, hidden from storefront
        String suffix = shortId();
        MvcResult created = mockMvc.perform(post("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "FE0 Product %s",
                                  "description": "Read API test",
                                  "skus": [{"skuCode": "FE0-%s", "skuName": "Standard", "priceFen": 3200}]
                                }
                                """.formatted(suffix, suffix)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode productNode = objectMapper.readTree(created.getResponse().getContentAsString());
        long productId = productNode.get("productId").asLong();
        long skuId = productNode.get("skus").get(0).get("skuId").asLong();

        mockMvc.perform(get("/api/v1/admin/products")
                        .param("status", "DRAFT")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].productId", hasItem((int) productId)));

        // Buyer forbidden on admin product list
        mockMvc.perform(get("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isForbidden());

        // Publish & init inventory -> queryable via /api/v1/inventory
        mockMvc.perform(post("/api/v1/admin/products/{id}/publish", productId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/dev/inventory/{skuId}/init", skuId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"availableQty\":15}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/inventory").param("skuIds", String.valueOf(skuId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].skuId").value(skuId))
                .andExpect(jsonPath("$[0].availableQty").value(15));

        // 2. Buyer places an order -> visible in buyer's own list (with orderItemId) and admin list, NOT other buyer's list
        MvcResult cartRes = mockMvc.perform(post("/api/v1/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":" + skuId + ",\"quantity\":1}"))
                .andExpect(status().isCreated())
                .andReturn();
        long cartVersion = objectMapper.readTree(cartRes.getResponse().getContentAsString()).get("version").asLong();
        MvcResult orderRes = mockMvc.perform(post("/api/v1/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                        .header("Idempotency-Key", "fe0-idem-" + shortId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items":[{"skuId":%d,"quantity":1,"cartVersion":%d}]}
                                """.formatted(skuId, cartVersion)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].orderItemId", notNullValue()))
                .andReturn();
        String orderNo = objectMapper.readTree(orderRes.getResponse().getContentAsString()).get("orderNo").asText();

        mockMvc.perform(get("/api/v1/orders")
                        .param("status", "PENDING_PAYMENT")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].orderNo").value(orderNo))
                .andExpect(jsonPath("$[0].items[0].orderItemId", notNullValue()));

        mockMvc.perform(get("/api/v1/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherBuyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/v1/admin/orders")
                        .param("status", "PENDING_PAYMENT")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].orderNo", hasItem(orderNo)))
                .andExpect(jsonPath("$.length()", greaterThanOrEqualTo(1)));

        // Buyer forbidden on admin order list
        mockMvc.perform(get("/api/v1/admin/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isForbidden());
    }

    private String obtainToken(String username, String role) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/dev/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"role\":\"" + role + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
    }

    private static String shortId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }
}
