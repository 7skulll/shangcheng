package com.shangcheng.mall.governance.ratelimit;

public record RateLimitDecision(boolean allowed, String blockedDimension, long retryAfterSeconds) {

    public static RateLimitDecision allow() {
        return new RateLimitDecision(true, null, 0L);
    }

    public static RateLimitDecision deny(String blockedDimension, long retryAfterSeconds) {
        return new RateLimitDecision(false, blockedDimension, Math.max(1L, retryAfterSeconds));
    }
}
