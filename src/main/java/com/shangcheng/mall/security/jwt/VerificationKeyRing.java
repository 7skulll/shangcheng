package com.shangcheng.mall.security.jwt;

import java.net.MalformedURLException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.RemoteJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import com.shangcheng.mall.security.config.AuthProperties;

/**
 * 按 kid 组织的验签密钥环。静态密钥（PEM 公钥或对称密钥）与远端 JWKS 可混用，
 * 同一 kid 只保留一份，避免远端与本地配置重复时出现多把候选密钥。
 */
public class VerificationKeyRing implements JWKSource<SecurityContext> {

    private final List<JWKSource<SecurityContext>> sources;
    private final Map<String, Instant> retireAfterByKid;
    private final Set<String> keyIds;
    private final Clock clock;

    private VerificationKeyRing(List<JWKSource<SecurityContext>> sources,
                                Map<String, Instant> retireAfterByKid,
                                Set<String> keyIds,
                                Clock clock) {
        this.sources = sources;
        this.retireAfterByKid = retireAfterByKid;
        this.keyIds = keyIds;
        this.clock = clock;
    }

    public static VerificationKeyRing from(AuthProperties.Jws jws) {
        return from(jws, Clock.systemUTC());
    }

    public static VerificationKeyRing from(AuthProperties.Jws jws, Clock clock) {
        List<JWK> staticKeys = new ArrayList<>();
        List<JWKSource<SecurityContext>> sources = new ArrayList<>();
        Map<String, Instant> retireAfter = new LinkedHashMap<>();
        Set<String> keyIds = new LinkedHashSet<>();

        for (AuthProperties.Key key : jws.getKeys()) {
            if (isBlank(key.getJwkSetUri()) && isBlank(key.getPublicKey()) && isBlank(key.getSecret())) {
                throw new IllegalStateException("mall.auth.jws.keys 中的密钥必须配置 jwk-set-uri、public-key 或 secret");
            }
            if (!isBlank(key.getJwkSetUri())) {
                sources.add(remoteJwkSet(key.getJwkSetUri()));
                continue;
            }
            JWK jwk = staticJwk(key);
            staticKeys.add(jwk);
            keyIds.add(jwk.getKeyID());
            if (key.getRetireAfter() != null) {
                retireAfter.put(jwk.getKeyID(), key.getRetireAfter());
            }
        }

        if (!staticKeys.isEmpty()) {
            sources.add(new ImmutableJWKSet<>(new JWKSet(staticKeys)));
        }
        if (sources.isEmpty()) {
            throw new IllegalStateException("mall.auth.jws.keys 至少需要一个可用的验签密钥");
        }
        return new VerificationKeyRing(List.copyOf(sources), Map.copyOf(retireAfter), Set.copyOf(keyIds),
                clock == null ? Clock.systemUTC() : clock);
    }

    public Set<String> keyIds() {
        return keyIds;
    }

    /** 返回该 kid 的退役时间，未配置时返回 null。 */
    public Instant retireAfter(String kid) {
        return kid == null ? null : retireAfterByKid.get(kid);
    }

    public Map<String, Instant> retireSchedule() {
        return retireAfterByKid;
    }

    @Override
    public List<JWK> get(JWKSelector selector, SecurityContext context) throws KeySourceException {
        Instant now = clock.instant();
        List<JWK> matched = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (JWKSource<SecurityContext> source : sources) {
            for (JWK candidate : source.get(selector, context)) {
                Instant retiredAt = retireAfter(candidate.getKeyID());
                if (retiredAt != null && !now.isBefore(retiredAt)) {
                    continue;
                }
                if (seen.add(candidate.toJSONString())) {
                    matched.add(candidate);
                }
            }
        }
        return matched;
    }

    private static JWK staticJwk(AuthProperties.Key key) {
        String kid = key.getKid();
        if (isBlank(kid)) {
            throw new IllegalStateException("静态验签密钥必须配置 kid，用于令牌头与轮换识别");
        }
        if (!isBlank(key.getSecret())) {
            return new OctetSequenceKey.Builder(key.getSecret().getBytes(StandardCharsets.UTF_8))
                    .keyID(kid)
                    .build();
        }
        return parsePemJwk(key.getPublicKey(), kid);
    }

    /**
     * 解析 X.509 SubjectPublicKeyInfo 公钥（-----BEGIN PUBLIC KEY-----）。
     * 只依赖 JDK，避免为解析 PEM 引入 BouncyCastle；IdP 的 JWKS 文档本身是 JSON，
     * 走 jwk-set-uri 时不需要这段逻辑。
     */
    private static JWK parsePemJwk(String rawPem, String kid) {
        if (isBlank(rawPem)) {
            throw new IllegalStateException("kid=" + kid + " 既没有 jwk-set-uri 也没有 public-key");
        }
        String pem = rawPem.replace("\\n", "\n").trim();
        if (!pem.contains("BEGIN PUBLIC KEY")) {
            throw new IllegalStateException(
                    "kid=" + kid + " 的公钥必须是 X.509 SPKI PEM（BEGIN PUBLIC KEY），PKCS#1 请先转换");
        }
        String base64 = pem.replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s", "");
        byte[] der;
        try {
            der = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("kid=" + kid + " 的公钥不是合法的 Base64", ex);
        }
        X509EncodedKeySpec spec = new X509EncodedKeySpec(der);
        try {
            RSAPublicKey rsa = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(spec);
            return new RSAKey.Builder(rsa).keyID(kid).build();
        } catch (GeneralSecurityException | ClassCastException rsaFailure) {
            try {
                ECPublicKey ec = (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(spec);
                return new ECKey.Builder(Curve.forECParameterSpec(ec.getParams()), ec).keyID(kid).build();
            } catch (GeneralSecurityException | ClassCastException ecFailure) {
                throw new IllegalStateException("kid=" + kid + " 的公钥既不是 RSA 也不是 EC", ecFailure);
            }
        }
    }

    private static JWKSource<SecurityContext> remoteJwkSet(String uri) {
        try {
            URI parsed = URI.create(uri);
            if (!"https".equalsIgnoreCase(parsed.getScheme()) && !"http".equalsIgnoreCase(parsed.getScheme())) {
                throw new IllegalStateException("jwk-set-uri 只支持 http/https: " + uri);
            }
            return new RemoteJWKSet<>(parsed.toURL());
        } catch (MalformedURLException ex) {
            throw new IllegalStateException("jwk-set-uri 格式不正确: " + uri, ex);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
