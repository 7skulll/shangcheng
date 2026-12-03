package com.shangcheng.mall.governance.ratelimit;

public record RateLimitDimension(String name, String key, int maxRequests) {
}
