package com.shangcheng.mall.release;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.shangcheng.mall.catalog.web.CatalogDtos;
import com.shangcheng.mall.payment.channel.TestPaymentChannel;
import com.shangcheng.mall.reconciliation.bill.TestPaymentChannelBillReader;
import com.shangcheng.mall.user.dev.DevAuthController;
import com.shangcheng.mall.user.dev.DevAuthTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 在 release 配置下验证正式认证边界、开发入口隔离、后台审计与运维端点。
 * 该测试本身就是发布自检的一部分：ReleaseSafetyGuard 在上下文启动时执行，
 * 只要发现 dev 入口或匿名认证上下文，整个测试类都不会通过。
 */
@SpringBootTest
@ActiveProfiles("release")
@AutoConfigureMockMvc
@DirtiesContext
class ReleaseSecurityIntegrationTest {

    private static final String ISSUER = "https://identity.test.local";
    private static final String AUDIENCE = "mall-api";
    private static final String KID = "k1";

    private static final KeyPair KEY_PAIR = generateKeyPair();
    private static final KeyPair FOREIGN_KEY_PAIR = generateKeyPair();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> System.getenv().getOrDefault("MALL_TEST_DB_URL", "jdbc:mysql://127.0.0.1:3306/mall_sc017_test"));
        registry.add("spring.datasource.username", () -> env("MALL_DB_USERNAME", "mall"));
        registry.add("spring.datasource.password", () -> env("MALL_DB_PASSWORD", "mall_dev_only"));
        registry.add("spring.data.redis.host", () -> env("MALL_REDIS_HOST", "127.0.0.1"));
        registry.add("spring.data.redis.port", () -> env("MALL_REDIS_PORT", "6379"));
        registry.add("mall.rocketmq.endpoint", () -> env("MALL_ROCKETMQ_ENDPOINT", "127.0.0.1:18081"));
        registry.add("mall.messaging.relay-enabled", () -> "false");
        registry.add("mall.messaging.consumer-enabled", () -> "false");
        registry.add("mall.messaging.scan-enabled", () -> "false");
        registry.add("mall.catalog.cache-key-prefix", () -> "mall:test:sc017:catalog:product:");
        registry.add("mall.cart.key-prefix", () -> "mall:test:sc017:cart:");
        registry.add("mall.auth.jws.issuer", () -> ISSUER);
        registry.add("mall.auth.jws.audience", () -> AUDIENCE);
        registry.add("mall.auth.jws.allowed-algorithms", () -> "RS256");
        registry.add("mall.auth.jws.keys[0].kid", () -> KID);
        registry.add("mall.auth.jws.keys[0].public-key", () -> pem((RSAPublicKey) KEY_PAIR.getPublic()));
    }

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ApplicationContext context;

    @Test
    void devAndMockEndpointsAreNotReachable() throws Exception {
        User admin = createUser("ADMIN");
        mvc.perform(post("/api/v1/dev/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"attacker\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/dev/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(token(admin))))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/dev/orders/ANY/mock-pay"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/dev/payments/ANY/cashier"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/dev/payments/ANY/confirm"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/dev/payments/ANY/fail"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/dev/payments/refunds/ANY"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/dev/inventory/1/init")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"availableQty\":100}"))
                .andExpect(status().isNotFound());

        assertThat(context.getBeansOfType(DevAuthController.class)).isEmpty();
        assertThat(context.getBeansOfType(DevAuthTokenService.class)).isEmpty();
    }

    @Test
    void requestsWithoutCredentialsAreRejected() throws Exception {
        mvc.perform(get("/api/v1/addresses"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void invalidCredentialsAreRejectedWithSpecificCodes() throws Exception {
        User buyer = createUser("BUYER");

        mvc.perform(get("/api/v1/addresses").header(HttpHeaders.AUTHORIZATION,
                        bearer(token(buyer, Instant.now().minusSeconds(600), KEY_PAIR))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_EXPIRED"));

        mvc.perform(get("/api/v1/addresses").header(HttpHeaders.AUTHORIZATION,
                        bearer(token(buyer, Instant.now().plusSeconds(600), FOREIGN_KEY_PAIR))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_SIGNATURE_INVALID"));

        mvc.perform(get("/api/v1/addresses").header(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_SCHEME_UNSUPPORTED"));

        String unlinked = mint(new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject("unlinked-" + UUID.randomUUID())
                .expirationTime(Date.from(Instant.now().plusSeconds(600)))
                .build(), KEY_PAIR);
        mvc.perform(get("/api/v1/addresses").header(HttpHeaders.AUTHORIZATION, bearer(unlinked)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("IDENTITY_NOT_LINKED"));
    }

    @Test
    void buyerCannotReachAdminEndpointsAndTheAttemptIsAudited() throws Exception {
        User buyer = createUser("BUYER");

        mvc.perform(post("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token(buyer)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(sampleProduct())))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token(buyer))))
                .andExpect(status().isForbidden());

        User admin = createUser("ADMIN");
        mvc.perform(get("/api/v1/admin/audit-logs")
                        .param("actorUserId", Long.toString(buyer.id()))
                        .param("outcome", "DENIED")
                        .param("pathPrefix", "/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token(admin))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total", greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.items[0].httpStatus").value(403))
                .andExpect(jsonPath("$.items[0].actorUserId").value(buyer.id()))
                .andExpect(jsonPath("$.items[0].requestPath").value("/api/v1/admin/products"));
    }

    @Test
    void adminOperationSucceedsAndIsAudited() throws Exception {
        User admin = createUser("ADMIN");
        CatalogDtos.CreateProductRequest request = sampleProduct();

        mvc.perform(post("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token(admin)))
                        .header("X-Request-Id", "release-test-request")
                        .header("X-Forwarded-For", "192.0.2.123")
                        .with(requestContext -> {
                            requestContext.setRemoteAddr("192.0.2.42");
                            return requestContext;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value(request.name()));

        mvc.perform(get("/api/v1/admin/audit-logs")
                        .param("actorUserId", Long.toString(admin.id()))
                        .param("pathPrefix", "/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token(admin))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].outcome").value("SUCCESS"))
                .andExpect(jsonPath("$.items[0].actorUsername").value(admin.username()))
                .andExpect(jsonPath("$.items[0].actorRole").value("ADMIN"))
                .andExpect(jsonPath("$.items[0].httpMethod").value("POST"))
                .andExpect(jsonPath("$.items[0].requestId").value("release-test-request"))
                .andExpect(jsonPath("$.items[0].clientIp").value("192.0.2.42"))
                .andExpect(jsonPath("$.items[0].durationMs", greaterThanOrEqualTo(0)));
    }

    @Test
    void roleComesFromDatabaseNotFromTokenClaim() throws Exception {
        User buyer = createUser("BUYER");
        String escalated = mint(new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject("subject-" + buyer.id())
                .claim("uid", buyer.id())
                .claim("role", "ADMIN")
                .expirationTime(Date.from(Instant.now().plusSeconds(600)))
                .build(), KEY_PAIR);

        mvc.perform(post("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(escalated))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(sampleProduct())))
                .andExpect(status().isForbidden());
    }

    @Test
    void buyerResourcesAreIsolatedBetweenAccounts() throws Exception {
        User owner = createUser("BUYER");
        User stranger = createUser("BUYER");

        String body = mvc.perform(post("/api/v1/addresses")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"receiverName":"张三","receiverPhone":"13800000000","province":"广东省",
                                 "city":"深圳市","district":"南山区","detail":"科技园 1 号","isDefault":true}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long addressId = json.readTree(body).path("addressId").asLong();

        mvc.perform(get("/api/v1/addresses/" + addressId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token(stranger))))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/v1/addresses")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token(stranger))))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        mvc.perform(get("/api/v1/addresses/" + addressId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addressId").value(addressId));
    }

    @Test
    void healthAndMetricsAreAvailableForReleaseMonitoring() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("mall_outbox_pending")));
    }

    @Test
    void releaseBeansReplaceDevelopmentWiring() {
        assertThat(context.getBeansOfType(com.shangcheng.mall.user.api.AuthContext.class)).hasSize(1);
        assertThat(context.getBean(com.shangcheng.mall.user.api.AuthContext.class))
                .isInstanceOf(com.shangcheng.mall.security.web.JwtAuthContext.class);
        assertThat(context.containsBean("verificationKeyRing")).isTrue();
        assertThat(context.getBeansOfType(TestPaymentChannel.class)).isEmpty();
        assertThat(context.getBeansOfType(TestPaymentChannelBillReader.class)).isEmpty();
        assertThat(context.getEnvironment().getProperty("server.forward-headers-strategy")).isEqualTo("none");
    }

    @Test
    void secondExternalSubjectClaimingAlreadyLinkedUserIsRejectedAndAudited() throws Exception {
        User admin = createUser("ADMIN");
        // First login binds (ISSUER, "subject-" + admin.id()) -> admin.id()
        mvc.perform(get("/api/v1/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token(admin))))
                .andExpect(status().isOk());

        // Another external subject tries to claim the same mall user id
        String hijackToken = mint(new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject("subject-conflict-" + UUID.randomUUID())
                .claim("uid", admin.id())
                .claim("preferred_username", admin.username())
                .claim("role", "ADMIN")
                .expirationTime(Date.from(Instant.now().plusSeconds(600)))
                .build(), KEY_PAIR);

        String reqId = "req-conflict-" + UUID.randomUUID().toString().substring(0, 8);
        mvc.perform(get("/api/v1/admin/audit-logs")
                        .header("X-Request-Id", reqId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(hijackToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("IDENTITY_LINK_CONFLICT"));

        Integer deniedCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM admin_audit_log WHERE request_id = ? AND outcome = 'DENIED' AND error_code = 'IDENTITY_LINK_CONFLICT'",
                Integer.class, reqId);
        assertThat(deniedCount).isEqualTo(1);
    }

    private CatalogDtos.CreateProductRequest sampleProduct() {
        String code = "SKU-" + UUID.randomUUID();
        return new CatalogDtos.CreateProductRequest("发布自检商品-" + code, "release smoke",
                java.util.List.of(new CatalogDtos.CreateSkuRequest(code, "规格", 1999L)));
    }

    private User createUser(String role) {
        String username = role.toLowerCase() + "-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("INSERT INTO mall_user (username, role, status, created_at, updated_at) "
                + "VALUES (?, ?, 'ACTIVE', NOW(3), NOW(3))", username, role);
        Long id = jdbc.queryForObject("SELECT id FROM mall_user WHERE username = ?", Long.class, username);
        return new User(id, username, role);
    }

    private String token(User user) throws Exception {
        return token(user, Instant.now().plusSeconds(600), KEY_PAIR);
    }

    private String token(User user, Instant expiresAt, KeyPair keyPair) throws Exception {
        return mint(new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject("subject-" + user.id())
                .claim("uid", user.id())
                .claim("preferred_username", user.username())
                .claim("role", user.role())
                .expirationTime(Date.from(expiresAt))
                .build(), keyPair);
    }

    private static String mint(JWTClaimsSet claims, KeyPair keyPair) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KID).build(), claims);
        jwt.sign(new RSASSASigner((RSAPrivateKey) keyPair.getPrivate()));
        return jwt.serialize();
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String pem(RSAPublicKey publicKey) {
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(publicKey.getEncoded());
        return "-----BEGIN PUBLIC KEY-----\n" + base64 + "\n-----END PUBLIC KEY-----";
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private record User(long id, String username, String role) {
    }
}
