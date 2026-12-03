package com.shangcheng.mall.security.jwt;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.shangcheng.mall.security.config.AuthProperties;
import com.shangcheng.mall.user.domain.UserAuthException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtVerifierTest {

    private static final String ISSUER = "https://identity.example.com";
    private static final String AUDIENCE = "mall-api";
    private static final Instant NOW = Instant.parse("2026-12-03T02:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final KeyPair KEY_PAIR = generateKeyPair();

    @Test
    void acceptsValidTokenAndReturnsClaims() throws Exception {
        TokenClaims claims = verifier(defaultJws()).verify(mint(validClaims(), "k1", KEY_PAIR, JWSAlgorithm.RS256));

        assertThat(claims.issuer()).isEqualTo(ISSUER);
        assertThat(claims.subject()).isEqualTo("subject-1");
        assertThat(claims.userIdClaim()).isEqualTo(42L);
        assertThat(claims.username()).isEqualTo("buyer-1");
        assertThat(claims.roleClaim()).isEqualTo("BUYER");
        assertThat(claims.keyId()).isEqualTo("k1");
    }

    @Test
    void rejectsExpiredToken() throws Exception {
        JWTClaimsSet claims = validClaims().expirationTime(Date.from(NOW.minusSeconds(120))).build();
        assertCode(() -> verifier(defaultJws()).verify(mint(claims, "k1", KEY_PAIR, JWSAlgorithm.RS256)),
                "TOKEN_EXPIRED");
    }

    @Test
    void acceptsTokenInsideConfiguredClockSkewOnly() throws Exception {
        JWTClaimsSet justExpired = validClaims().expirationTime(Date.from(NOW.minusSeconds(10))).build();
        assertThat(verifier(defaultJws()).verify(mint(justExpired, "k1", KEY_PAIR, JWSAlgorithm.RS256)).subject())
                .isEqualTo("subject-1");

        AuthProperties.Jws noSkew = defaultJws();
        noSkew.setClockSkew(java.time.Duration.ZERO);
        assertCode(() -> verifier(noSkew).verify(mint(justExpired, "k1", KEY_PAIR, JWSAlgorithm.RS256)),
                "TOKEN_EXPIRED");
    }

    @Test
    void rejectsTokenThatIsNotValidYet() throws Exception {
        JWTClaimsSet claims = validClaims().notBeforeTime(Date.from(NOW.plusSeconds(600))).build();
        assertCode(() -> verifier(defaultJws()).verify(mint(claims, "k1", KEY_PAIR, JWSAlgorithm.RS256)),
                "TOKEN_NOT_YET_VALID");
    }

    @Test
    void rejectsTokenWithoutExpiry() throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER).audience(AUDIENCE).subject("subject-1").build();
        assertCode(() -> verifier(defaultJws()).verify(mint(claims, "k1", KEY_PAIR, JWSAlgorithm.RS256)),
                "TOKEN_EXPIRY_MISSING");
    }

    @Test
    void rejectsForeignIssuer() throws Exception {
        JWTClaimsSet claims = validClaims().issuer("https://evil.example.com").build();
        assertCode(() -> verifier(defaultJws()).verify(mint(claims, "k1", KEY_PAIR, JWSAlgorithm.RS256)),
                "TOKEN_ISSUER_MISMATCH");
    }

    @Test
    void rejectsTokenForAnotherAudience() throws Exception {
        JWTClaimsSet claims = validClaims().audience("other-api").build();
        assertCode(() -> verifier(defaultJws()).verify(mint(claims, "k1", KEY_PAIR, JWSAlgorithm.RS256)),
                "TOKEN_AUDIENCE_MISMATCH");
    }

    @Test
    void rejectsSymmetricAlgorithmWhenOnlyAsymmetricIsAllowed() throws Exception {
        String token = mint(validClaims(), "k1", KEY_PAIR, JWSAlgorithm.HS256);
        assertCode(() -> verifier(defaultJws()).verify(token), "TOKEN_ALGORITHM_REJECTED");
    }

    @Test
    void rejectsUnsignedToken() throws Exception {
        String header = base64Url("{\"alg\":\"none\",\"typ\":\"JWT\"}");
        String payload = base64Url("{\"iss\":\"" + ISSUER + "\",\"sub\":\"subject-1\",\"exp\":"
                + NOW.plusSeconds(600).getEpochSecond() + "}");
        String unsigned = header + "." + payload + ".";

        // 无签名令牌在解析阶段就缺少 signature 段，nimbus 直接判为格式错误；
        // 无论落在哪一个分支，都必须是被拒绝而不是被当作匿名或已认证请求。
        assertThatThrownBy(() -> verifier(defaultJws()).verify(unsigned))
                .isInstanceOf(UserAuthException.class)
                .extracting(ex -> ((UserAuthException) ex).getCode())
                .isIn("TOKEN_MALFORMED", "TOKEN_ALGORITHM_REJECTED");
    }

    @Test
    void rejectsTamperedPayload() throws Exception {
        String token = mint(validClaims(), "k1", KEY_PAIR, JWSAlgorithm.RS256);
        String[] parts = token.split("\\.");
        String forgedPayload = base64Url("{\"iss\":\"" + ISSUER + "\",\"sub\":\"other\",\"uid\":1,\"exp\":"
                + NOW.plusSeconds(600).getEpochSecond() + "}");
        String forged = parts[0] + "." + forgedPayload + "." + parts[2];

        assertCode(() -> verifier(defaultJws()).verify(forged), "TOKEN_SIGNATURE_INVALID");
    }

    @Test
    void rejectsUnknownKeyId() throws Exception {
        assertCode(() -> verifier(defaultJws()).verify(mint(validClaims(), "unknown", KEY_PAIR, JWSAlgorithm.RS256)),
                "TOKEN_SIGNATURE_INVALID");
    }

    @Test
    void rejectsRetiredSigningKey() throws Exception {
        AuthProperties.Jws jws = defaultJws();
        jws.getKeys().getFirst().setRetireAfter(NOW.minusSeconds(1));

        assertCode(() -> verifier(jws).verify(mint(validClaims(), "k1", KEY_PAIR, JWSAlgorithm.RS256)),
                "TOKEN_KEY_RETIRED");
    }

    @Test
    void acceptsNewKeyWhileOldKeyStillTrusted() throws Exception {
        KeyPair rotated = generateKeyPair();
        AuthProperties.Jws jws = defaultJws();
        jws.getKeys().add(publicKey("k2", rotated));
        jws.getKeys().getFirst().setRetireAfter(NOW.plusSeconds(3600));

        assertThat(verifier(jws).verify(mint(validClaims(), "k2", rotated, JWSAlgorithm.RS256)).keyId())
                .isEqualTo("k2");
        assertThat(verifier(jws).verify(mint(validClaims(), "k1", KEY_PAIR, JWSAlgorithm.RS256)).keyId())
                .isEqualTo("k1");
    }

    @Test
    void rejectsMalformedToken() throws Exception {
        assertCode(() -> verifier(defaultJws()).verify("not-a-jwt"), "TOKEN_MALFORMED");
    }

    @Test
    void refusesToStartWithoutIssuer() throws Exception {
        AuthProperties.Jws jws = defaultJws();
        jws.setIssuer(" ");
        assertThatThrownBy(() -> verifier(jws)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsRetiredKeyEvenWhenTokenOmitsKidHeader() throws Exception {
        AuthProperties.Jws jws = defaultJws();
        AuthProperties.Key retiredKey = publicKey("k-retired", KEY_PAIR);
        retiredKey.setRetireAfter(NOW.minusSeconds(1));
        jws.setKeys(new java.util.ArrayList<>(List.of(retiredKey, publicKey("k-active", generateKeyPair()))));

        String tokenWithoutKid = mint(validClaims(), null, KEY_PAIR, JWSAlgorithm.RS256);
        assertCode(() -> verifier(jws).verify(tokenWithoutKid), "TOKEN_SIGNATURE_INVALID");
    }

    private static void assertCode(Executable executable, String expectedCode) {
        assertThatThrownBy(executable::execute)
                .isInstanceOf(UserAuthException.class)
                .extracting(ex -> ((UserAuthException) ex).getCode())
                .isEqualTo(expectedCode);
    }

    private static JwtVerifier verifier(AuthProperties.Jws jws) {
        return new JwtVerifier(jws, VerificationKeyRing.from(jws, CLOCK), CLOCK);
    }

    private static AuthProperties.Jws defaultJws() {
        AuthProperties.Jws jws = new AuthProperties.Jws();
        jws.setIssuer(ISSUER);
        jws.setAudience(AUDIENCE);
        jws.setAllowedAlgorithms(List.of("RS256"));
        jws.setKeys(new java.util.ArrayList<>(List.of(publicKey("k1", KEY_PAIR))));
        return jws;
    }

    private static AuthProperties.Key publicKey(String kid, KeyPair keyPair) {
        AuthProperties.Key key = new AuthProperties.Key();
        key.setKid(kid);
        key.setPublicKey(pem((RSAPublicKey) keyPair.getPublic()));
        return key;
    }

    private static JWTClaimsSet.Builder validClaims() {
        return new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject("subject-1")
                .claim("uid", 42L)
                .claim("preferred_username", "buyer-1")
                .claim("role", "BUYER")
                .issueTime(Date.from(NOW))
                .expirationTime(Date.from(NOW.plusSeconds(600)));
    }

    private static String mint(JWTClaimsSet.Builder claims, String kid, KeyPair keyPair, JWSAlgorithm algorithm)
            throws Exception {
        return mint(claims.build(), kid, keyPair, algorithm);
    }

    private static String mint(JWTClaimsSet claims, String kid, KeyPair keyPair, JWSAlgorithm algorithm)
            throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(algorithm).keyID(kid).build(), claims);
        if (JWSAlgorithm.Family.RSA.contains(algorithm)) {
            jwt.sign(new RSASSASigner((RSAPrivateKey) keyPair.getPrivate()));
        } else {
            jwt.sign(new MACSigner("test-secret-value-that-is-long-enough-32".getBytes(StandardCharsets.UTF_8)));
        }
        return jwt.serialize();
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

    private static String base64Url(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
