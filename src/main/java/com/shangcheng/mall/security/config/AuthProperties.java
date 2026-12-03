package com.shangcheng.mall.security.config;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 正式认证配置。只有 {@link Mode#JWT} 会在发布环境生效；
 * {@link Mode#DISABLED} 保留给未接入身份服务的环境，此时所有受保护接口返回 401。
 */
@ConfigurationProperties("mall.auth")
public class AuthProperties {

    public enum Mode {
        DISABLED,
        JWT
    }

    private Mode mode = Mode.DISABLED;
    private Jws jws = new Jws();

    public Mode getMode() {
        return mode;
    }

    public void setMode(Mode mode) {
        this.mode = mode;
    }

    public Jws getJws() {
        return jws;
    }

    public void setJws(Jws jws) {
        this.jws = jws;
    }

    public static class Jws {

        /** 允许的签名算法白名单，未列出的算法（含 none）一律拒绝。 */
        private List<String> allowedAlgorithms = new ArrayList<>(List.of("RS256", "ES256"));

        /** 令牌签发方，必须与 iss 声明完全一致。 */
        private String issuer;

        /** 受众，配置后必须出现在 aud 声明中；为空表示不校验受众。 */
        private String audience;

        /** 允许的时钟偏差，用于 exp 与 nbf 校验。 */
        private Duration clockSkew = Duration.ofSeconds(30);

        /** 承载商城用户主键的声明名，用于首次绑定外部身份。 */
        private String userIdClaim = "uid";

        private String usernameClaim = "preferred_username";

        /** 令牌中的角色声明名，仅用于与库中角色比对漂移，不参与授权判定。 */
        private String roleClaim = "role";

        private List<Key> keys = new ArrayList<>();

        public List<String> getAllowedAlgorithms() {
            return allowedAlgorithms;
        }

        public void setAllowedAlgorithms(List<String> allowedAlgorithms) {
            this.allowedAlgorithms = allowedAlgorithms;
        }

        public String getIssuer() {
            return issuer;
        }

        public void setIssuer(String issuer) {
            this.issuer = issuer;
        }

        public String getAudience() {
            return audience;
        }

        public void setAudience(String audience) {
            this.audience = audience;
        }

        public Duration getClockSkew() {
            return clockSkew;
        }

        public void setClockSkew(Duration clockSkew) {
            this.clockSkew = clockSkew;
        }

        public String getUserIdClaim() {
            return userIdClaim;
        }

        public void setUserIdClaim(String userIdClaim) {
            this.userIdClaim = userIdClaim;
        }

        public String getUsernameClaim() {
            return usernameClaim;
        }

        public void setUsernameClaim(String usernameClaim) {
            this.usernameClaim = usernameClaim;
        }

        public String getRoleClaim() {
            return roleClaim;
        }

        public void setRoleClaim(String roleClaim) {
            this.roleClaim = roleClaim;
        }

        public List<Key> getKeys() {
            return keys;
        }

        public void setKeys(List<Key> keys) {
            this.keys = keys;
        }
    }

    /** 单个验签密钥。三种来源按 jwk-set-uri、public-key、secret 顺序择一。 */
    public static class Key {

        private String kid;

        private String jwkSetUri;

        /** PEM 编码的公钥，支持多行或带 \n 转义的单行。 */
        private String publicKey;

        /** 对称密钥，仅用于 HS256，需显式加入 allowed-algorithms。 */
        private String secret;

        /** 退役时间，超过该时刻用此 kid 签发的令牌一律失效。 */
        private Instant retireAfter;

        public String getKid() {
            return kid;
        }

        public void setKid(String kid) {
            this.kid = kid;
        }

        public String getJwkSetUri() {
            return jwkSetUri;
        }

        public void setJwkSetUri(String jwkSetUri) {
            this.jwkSetUri = jwkSetUri;
        }

        public String getPublicKey() {
            return publicKey;
        }

        public void setPublicKey(String publicKey) {
            this.publicKey = publicKey;
        }

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret;
        }

        public Instant getRetireAfter() {
            return retireAfter;
        }

        public void setRetireAfter(Instant retireAfter) {
            this.retireAfter = retireAfter;
        }
    }
}
