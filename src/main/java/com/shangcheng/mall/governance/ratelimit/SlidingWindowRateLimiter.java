package com.shangcheng.mall.governance.ratelimit;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

@Component
public class SlidingWindowRateLimiter {

    /**
     * Atomic multi-dimensional sliding-window rate limiter using Redis ZSETs.
     *
     * KEYS[1..N]: Redis keys for each dimension (user, ip, resource, ...).
     * ARGV[1]: current timestamp in milliseconds (nowMs)
     * ARGV[2]: window duration in milliseconds (windowMs)
     * ARGV[3]: unique request member id
     * ARGV[4..N+3]: maxRequests limit for each corresponding KEYS[i]
     *
     * Returns {1, 0, 0} if allowed (and records the request in all KEYS),
     * or {0, blockedIndex (1-based), retryAfterSeconds} if any dimension exceeds its limit
     * without recording into any dimension.
     */
    private static final String MULTI_SLIDING_WINDOW_LUA = """
            local nowMs = tonumber(ARGV[1])
            local windowMs = tonumber(ARGV[2])
            local member = ARGV[3]
            local windowStart = nowMs - windowMs
            local keyCount = #KEYS

            for i = 1, keyCount do
                local key = KEYS[i]
                local limit = tonumber(ARGV[3 + i])
                redis.call('ZREMRANGEBYSCORE', key, '-inf', windowStart)
                local current = redis.call('ZCARD', key)
                if current >= limit then
                    local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
                    local retryMs = windowMs
                    if oldest ~= nil and #oldest >= 2 then
                        local oldestScore = tonumber(oldest[2])
                        retryMs = (oldestScore + windowMs) - nowMs
                    end
                    if retryMs < 1000 then
                        retryMs = 1000
                    end
                    local retrySec = math.ceil(retryMs / 1000)
                    return {0, i, retrySec}
                end
            end

            local ttlMs = windowMs + 1000
            for i = 1, keyCount do
                local key = KEYS[i]
                redis.call('ZADD', key, nowMs, member)
                redis.call('PEXPIRE', key, ttlMs)
            end
            return {1, 0, 0}
            """;

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<List> script;

    public SlidingWindowRateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.script = new DefaultRedisScript<>();
        this.script.setScriptText(MULTI_SLIDING_WINDOW_LUA);
        this.script.setResultType(List.class);
    }

    public RateLimitDecision tryAcquire(List<RateLimitDimension> dimensions, Duration window) {
        return tryAcquire(dimensions, window, System.currentTimeMillis());
    }

    public RateLimitDecision tryAcquire(List<RateLimitDimension> dimensions, Duration window, long nowMs) {
        if (dimensions == null || dimensions.isEmpty()) {
            return RateLimitDecision.allow();
        }
        List<RateLimitDimension> active = dimensions.stream()
                .filter(d -> d != null && d.maxRequests() > 0)
                .toList();
        if (active.isEmpty()) {
            return RateLimitDecision.allow();
        }

        long windowMs = Math.max(100L, window.toMillis());
        List<String> keys = new ArrayList<>(active.size());
        Object[] args = new Object[3 + active.size()];
        args[0] = String.valueOf(nowMs);
        args[1] = String.valueOf(windowMs);
        args[2] = nowMs + "-" + UUID.randomUUID().toString().replace("-", "");
        for (int i = 0; i < active.size(); i++) {
            keys.add(active.get(i).key());
            args[3 + i] = String.valueOf(active.get(i).maxRequests());
        }

        List<?> raw = redisTemplate.execute(script, keys, args);
        if (raw == null || raw.size() < 3) {
            return RateLimitDecision.allow();
        }
        long allowed = toLong(raw.get(0));
        if (allowed == 1L) {
            return RateLimitDecision.allow();
        }
        int blockedIndex = (int) toLong(raw.get(1));
        long retryAfterSec = Math.max(1L, toLong(raw.get(2)));
        String dimName = (blockedIndex >= 1 && blockedIndex <= active.size())
                ? active.get(blockedIndex - 1).name()
                : "unknown";
        return RateLimitDecision.deny(dimName, retryAfterSec);
    }

    private static long toLong(Object val) {
        if (val instanceof Number n) {
            return n.longValue();
        }
        return Long.parseLong(String.valueOf(val));
    }
}
