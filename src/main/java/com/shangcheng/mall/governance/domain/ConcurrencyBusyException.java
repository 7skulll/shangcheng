package com.shangcheng.mall.governance.domain;

public class ConcurrencyBusyException extends RuntimeException {

    private final String lockKey;
    private final long retryAfterSeconds;

    public ConcurrencyBusyException(String lockKey, long retryAfterSeconds) {
        super("Resource is busy, please retry later: " + lockKey);
        this.lockKey = lockKey;
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public String getLockKey() {
        return lockKey;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
