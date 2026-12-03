package com.shangcheng.mall.security.jwt;

import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.proc.BadJOSEException;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import com.shangcheng.mall.security.config.AuthProperties;
import com.shangcheng.mall.user.domain.UserAuthException;

/**
 * 校验外部签发的 JWT。校验顺序为：结构、算法白名单、密钥退役窗口、签名、声明（iss/aud/exp/nbf）。
 * 任一环节失败都抛出 401 并带上具体错误码，便于网关与审计区分「无凭据」和「凭据失效」。
 */
public class JwtVerifier {

    private static final int MAX_SUBJECT_LENGTH = 191;

    private final AuthProperties.Jws config;
    private final VerificationKeyRing keyRing;
    private final DefaultJWTProcessor<SecurityContext> processor;
    private final Set<JWSAlgorithm> allowedAlgorithms;
    private final Clock clock;

    public JwtVerifier(AuthProperties.Jws config, VerificationKeyRing keyRing, Clock clock) {
        if (config.getIssuer() == null || config.getIssuer().isBlank()) {
            throw new IllegalStateException("mall.auth.jws.issuer 未配置，拒绝启动");
        }
        this.config = config;
        this.keyRing = keyRing;
        this.clock = clock;
        this.allowedAlgorithms = parseAlgorithms(config.getAllowedAlgorithms());
        this.processor = new DefaultJWTProcessor<>();
        this.processor.setJWSKeySelector(new JWSVerificationKeySelector<>(allowedAlgorithms, keyRing));
        // nimbus 默认用系统时钟校验 exp/nbf，这里关闭，统一由本类的 Clock 与 clock-skew 配置判定，
        // 既保证时间来源唯一，也让测试可以固定时间。
        this.processor.setJWTClaimsSetVerifier((claims, context) -> {
        });
    }

    public TokenClaims verify(String rawToken) {
        SignedJWT jwt = parse(rawToken);
        JWSHeader header = jwt.getHeader();

        JWSAlgorithm algorithm = header.getAlgorithm();
        if (algorithm == null || !allowedAlgorithms.contains(algorithm)) {
            throw UserAuthException.unauthorized("TOKEN_ALGORITHM_REJECTED",
                    "Token signing algorithm is not accepted");
        }

        String kid = header.getKeyID();
        Instant retireAfter = keyRing.retireAfter(kid);
        if (retireAfter != null && !clock.instant().isBefore(retireAfter)) {
            throw UserAuthException.unauthorized("TOKEN_KEY_RETIRED",
                    "Token signing key has been retired");
        }

        JWTClaimsSet claims = verifySignature(jwt);
        verifyIssuer(claims);
        verifyAudience(claims);
        verifyTimeWindow(claims);

        String subject = claims.getSubject();
        if (subject == null || subject.isBlank()) {
            throw UserAuthException.unauthorized("TOKEN_SUBJECT_MISSING", "Token has no subject");
        }
        if (subject.length() > MAX_SUBJECT_LENGTH) {
            throw UserAuthException.unauthorized("TOKEN_SUBJECT_TOO_LONG", "Token subject is too long");
        }

        return new TokenClaims(
                claims.getIssuer(),
                subject,
                stringClaim(claims, config.getUsernameClaim()),
                longClaim(claims, config.getUserIdClaim()),
                stringClaim(claims, config.getRoleClaim()),
                claims.getExpirationTime() == null ? null : claims.getExpirationTime().toInstant(),
                kid);
    }

    private SignedJWT parse(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw UserAuthException.unauthorized("TOKEN_MISSING", "Bearer token is missing");
        }
        try {
            return SignedJWT.parse(rawToken.trim());
        } catch (ParseException ex) {
            throw UserAuthException.unauthorized("TOKEN_MALFORMED", "Token is not a well formed JWS");
        }
    }

    private JWTClaimsSet verifySignature(SignedJWT jwt) {
        try {
            return processor.process(jwt, null);
        } catch (JOSEException | BadJOSEException ex) {
            throw UserAuthException.unauthorized("TOKEN_SIGNATURE_INVALID",
                    "Token signature or key cannot be verified");
        }
    }

    private void verifyIssuer(JWTClaimsSet claims) {
        String expected = config.getIssuer();
        if (expected == null || expected.isBlank()) {
            throw new IllegalStateException("mall.auth.jws.issuer 未配置，拒绝校验任何令牌");
        }
        if (!expected.equals(claims.getIssuer())) {
            throw UserAuthException.unauthorized("TOKEN_ISSUER_MISMATCH", "Token issuer is not trusted");
        }
    }

    private void verifyAudience(JWTClaimsSet claims) {
        String expected = config.getAudience();
        if (expected == null || expected.isBlank()) {
            return;
        }
        List<String> audience = claims.getAudience();
        if (audience == null || !audience.contains(expected)) {
            throw UserAuthException.unauthorized("TOKEN_AUDIENCE_MISMATCH", "Token audience is not this API");
        }
    }

    private void verifyTimeWindow(JWTClaimsSet claims) {
        Instant now = clock.instant();
        long skewSeconds = config.getClockSkew() == null ? 0 : config.getClockSkew().toSeconds();

        if (claims.getExpirationTime() == null) {
            throw UserAuthException.unauthorized("TOKEN_EXPIRY_MISSING", "Token has no expiry");
        }
        Instant expiresAt = claims.getExpirationTime().toInstant();
        if (!expiresAt.plusSeconds(skewSeconds).isAfter(now)) {
            throw UserAuthException.unauthorized("TOKEN_EXPIRED", "Token has expired");
        }

        if (claims.getNotBeforeTime() != null) {
            Instant notBefore = claims.getNotBeforeTime().toInstant();
            if (notBefore.minusSeconds(skewSeconds).isAfter(now)) {
                throw UserAuthException.unauthorized("TOKEN_NOT_YET_VALID", "Token is not valid yet");
            }
        }

        if (claims.getIssueTime() != null) {
            Instant issuedAt = claims.getIssueTime().toInstant();
            if (issuedAt.minusSeconds(skewSeconds).isAfter(now)) {
                throw UserAuthException.unauthorized("TOKEN_ISSUED_IN_FUTURE", "Token was issued in the future");
            }
        }
    }

    private static String stringClaim(JWTClaimsSet claims, String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return claims.getStringClaim(name);
        } catch (ParseException ex) {
            throw UserAuthException.unauthorized("TOKEN_CLAIM_INVALID", "Claim " + name + " must be a string");
        }
    }

    private static Long longClaim(JWTClaimsSet claims, String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return claims.getLongClaim(name);
        } catch (ParseException ex) {
            throw UserAuthException.unauthorized("TOKEN_CLAIM_INVALID", "Claim " + name + " must be a number");
        }
    }

    private static Set<JWSAlgorithm> parseAlgorithms(List<String> configured) {
        if (configured == null || configured.isEmpty()) {
            throw new IllegalStateException("mall.auth.jws.allowed-algorithms 不能为空");
        }
        Set<JWSAlgorithm> algorithms = new LinkedHashSet<>();
        for (String name : configured) {
            JWSAlgorithm algorithm = JWSAlgorithm.parse(name.trim());
            if (JWSAlgorithm.NONE.equals(algorithm)) {
                throw new IllegalStateException("不允许把 none 加入签名算法白名单");
            }
            algorithms.add(algorithm);
        }
        return Set.copyOf(algorithms);
    }
}
