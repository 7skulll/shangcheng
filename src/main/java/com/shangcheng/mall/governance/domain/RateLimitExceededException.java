package com.shangcheng.mall.governance.domain;

public class RateLimitExceededException extends RuntimeException {

    private final String dimension;
    private final long retryAfterSeconds;

    public RateLimitExceededException(String dimension, long retryAfterSeconds) {
        super("Rate limit exceeded on dimension " + dimension + "; retry after " + retryAfterSeconds + "s");
        this.dimension = dimension;
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public String getDimension() {
        return dimension;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
