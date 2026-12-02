package com.shangcheng.mall.catalog;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.cart.api.CartCheckoutService;
import com.shangcheng.mall.cart.api.CartItemSnapshot;
import com.shangcheng.mall.cart.api.CartItemVersion;
import com.shangcheng.mall.cart.service.RedisCartService;
import com.shangcheng.mall.catalog.api.CatalogQueryService;
import com.shangcheng.mall.catalog.api.CatalogSkuSnapshot;
import com.shangcheng.mall.catalog.service.ProductCacheService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CatalogAndCartIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private ProductCacheService productCacheService;

    @Autowired
    private CatalogQueryService catalogQueryService;

    @Autowired
    private RedisCartService redisCartService;

    @Autowired
    private CartCheckoutService cartCheckoutService;

    @Test
    void adminAuthCatalogCacheRefreshAndRedisCartVersionedCleanup() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        TokenInfo admin = issueToken("admin_" + suffix, "ADMIN");
        TokenInfo buyer1 = issueToken("buyer1_" + suffix, "BUYER");
        TokenInfo buyer2 = issueToken("buyer2_" + suffix, "BUYER");

        // Unauthenticated request to protected endpoint is rejected
        mockMvc.perform(get("/api/v1/cart"))
                .andExpect(status().isUnauthorized());

        // Buyer cannot access admin endpoint
        mockMvc.perform(post("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Unauthorized Product",
                                  "description": "Should fail",
                                  "skus": [{"skuCode": "UNAUTH-%s", "skuName": "S1", "priceFen": 100}]
                                }
                                """.formatted(suffix)))
                .andExpect(status().isForbidden());

        // Admin creates product with 2 SKUs
        MvcResult createResult = mockMvc.perform(post("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Mechanical Keyboard %s",
                                  "description": "Tactile keyboard",
                                  "skus": [
                                    {"skuCode": "KB-RED-%s", "skuName": "Red Switch", "priceFen": 29900},
                                    {"skuCode": "KB-BLU-%s", "skuName": "Blue Switch", "priceFen": 31900}
                                  ]
                                }
                                """.formatted(suffix, suffix, suffix)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andReturn();

        JsonNode created = objectMapper.readTree(createResult.getResponse().getContentAsString());
        long productId = created.get("productId").asLong();
        long skuAId = created.get("skus").get(0).get("skuId").asLong();
        long skuBId = created.get("skus").get(1).get("skuId").asLong();

        // Publish product -> ON_SALE and cache populated
        mockMvc.perform(post("/api/v1/admin/products/{id}/publish", productId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ON_SALE"));

        // Browse product detail hits Redis cache
        mockMvc.perform(get("/api/v1/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.skus[0].priceFen").value(29900));

        String cachedBefore = redisTemplate.opsForValue().get(productCacheService.cacheKey(productId));
        assertThat(cachedBefore).isNotNull().contains("29900");

        // Admin updates product & SKU price -> Redis cache is refreshed
        mockMvc.perform(put("/api/v1/admin/products/{id}", productId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Mechanical Keyboard Pro %s",
                                  "description": "Updated description",
                                  "skus": [
                                    {"skuId": %d, "skuName": "Red Switch V2", "priceFen": 25900, "status": "ACTIVE"},
                                    {"skuId": %d, "skuName": "Blue Switch", "priceFen": 31900, "status": "ACTIVE"}
                                  ]
                                }
                                """.formatted(suffix, skuAId, skuBId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Mechanical Keyboard Pro " + suffix))
                .andExpect(jsonPath("$.skus[0].priceFen").value(25900));

        String cachedAfter = redisTemplate.opsForValue().get(productCacheService.cacheKey(productId));
        assertThat(cachedAfter).isNotNull().contains("25900").contains("Mechanical Keyboard Pro " + suffix);

        mockMvc.perform(get("/api/v1/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.skus[0].priceFen").value(25900));

        // Direct DB snapshot query reflects live DB values
        Map<Long, CatalogSkuSnapshot> snapshots = catalogQueryService.getSkuSnapshotsFromDb(List.of(skuAId, skuBId));
        assertThat(snapshots.get(skuAId).unitPriceFen()).isEqualTo(25900L);
        assertThat(snapshots.get(skuAId).sellable()).isTrue();

        try {
            // Buyer 1 adds SKU A and SKU B to cart
            mockMvc.perform(post("/api/v1/cart/items")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer1.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"skuId": %d, "quantity": 1}
                                    """.formatted(skuAId)))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/cart/items")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer1.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"skuId": %d, "quantity": 2}
                                    """.formatted(skuBId)))
                    .andExpect(status().isCreated());

            // Buyer 2 adds SKU A to their own cart -> isolated from Buyer 1
            mockMvc.perform(post("/api/v1/cart/items")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer2.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"skuId": %d, "quantity": 5}
                                    """.formatted(skuAId)))
                    .andExpect(status().isCreated());

            mockMvc.perform(get("/api/v1/cart")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer1.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.userId").value(buyer1.userId()))
                    .andExpect(jsonPath("$.items.length()").value(2));

            mockMvc.perform(get("/api/v1/cart")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer2.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.userId").value(buyer2.userId()))
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].quantity").value(5));

            List<CartItemSnapshot> initialItems = cartCheckoutService.listSelectedItems(buyer1.userId());
            long skuAVersion = initialItems.stream().filter(item -> item.skuId() == skuAId)
                    .findFirst().orElseThrow().version();
            long skuBVersion = initialItems.stream().filter(item -> item.skuId() == skuBId)
                    .findFirst().orElseThrow().version();

            // Updating SKU A advances its version.
            mockMvc.perform(put("/api/v1/cart/items/{skuId}", skuAId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer1.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"quantity": 3, "selected": true}
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.quantity").value(3));

            // Checkout cleans up with a stale version for SKU A and the current version for SKU B
            int removed = cartCheckoutService.removeMatchingVersionItems(
                    buyer1.userId(),
                    List.of(new CartItemVersion(skuAId, skuAVersion), new CartItemVersion(skuBId, skuBVersion)));
            assertThat(removed).isEqualTo(1);

            // SKU B was removed, the updated SKU A was preserved
            List<CartItemSnapshot> remainingBuyer1 = cartCheckoutService.listSelectedItems(buyer1.userId());
            assertThat(remainingBuyer1).hasSize(1);
            assertThat(remainingBuyer1.get(0).skuId()).isEqualTo(skuAId);
            assertThat(remainingBuyer1.get(0).quantity()).isEqualTo(3);
            assertThat(remainingBuyer1.get(0).version()).isGreaterThan(skuAVersion);

            // Buyer 2's cart is completely unaffected
            List<CartItemSnapshot> remainingBuyer2 = cartCheckoutService.listSelectedItems(buyer2.userId());
            assertThat(remainingBuyer2).hasSize(1);
            assertThat(remainingBuyer2.get(0).quantity()).isEqualTo(5);

            // Unselecting SKU A excludes it from listSelectedItems
            mockMvc.perform(put("/api/v1/cart/items/{skuId}", skuAId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer1.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"quantity": 3, "selected": false}
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.selected").value(false));

            assertThat(cartCheckoutService.listSelectedItems(buyer1.userId())).isEmpty();

            mockMvc.perform(delete("/api/v1/cart")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer1.token()))
                    .andExpect(status().isNoContent());
            assertThat(redisCartService.listAllItems(buyer1.userId())).isEmpty();
            CartItemSnapshot first = redisCartService.addItem(buyer1.userId(), skuAId, 1);
            redisCartService.removeItem(buyer1.userId(), skuAId);
            CartItemSnapshot readded = redisCartService.addItem(buyer1.userId(), skuAId, 2);
            assertThat(redisCartService.removeMatchingVersionItems(
                    buyer1.userId(), List.of(new CartItemVersion(skuAId, first.version())))).isZero();

            redisCartService.clearCart(buyer1.userId());
            redisCartService.addItem(buyer1.userId(), skuAId, Integer.MAX_VALUE);
            assertThat(redisCartService.removeMatchingVersionItems(
                    buyer1.userId(), List.of(new CartItemVersion(skuAId, readded.version())))).isZero();
            mockMvc.perform(post("/api/v1/cart/items")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyer1.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"skuId\": %d, \"quantity\": 1}".formatted(skuAId)))
                    .andExpect(status().isBadRequest());
            assertThat(redisCartService.listSelectedItems(buyer1.userId()).getFirst().quantity())
                    .isEqualTo(Integer.MAX_VALUE);
        } finally {
            redisCartService.clearCart(buyer1.userId());
            redisCartService.clearCart(buyer2.userId());
            productCacheService.evict(productId);
        }
    }

    private TokenInfo issueToken(String username, String role) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/dev/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username": "%s", "role": "%s"}
                                """.formatted(username, role)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return new TokenInfo(json.get("token").asText(), json.get("user").get("userId").asLong());
    }

    private record TokenInfo(String token, long userId) {
    }
}
