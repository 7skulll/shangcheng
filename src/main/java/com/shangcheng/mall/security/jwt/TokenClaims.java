package com.shangcheng.mall.security.jwt;

import java.time.Instant;

/** 通过验签与声明校验后的令牌内容，尚未与本商城用户关联。 */
public record TokenClaims(String issuer,
                          String subject,
                          String username,
                          Long userIdClaim,
                          String roleClaim,
                          Instant expiresAt,
                          String keyId) {
}
