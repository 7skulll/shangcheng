package com.shangcheng.mall.messaging.service;

import java.util.function.DoubleSupplier;

public class ConsumerRateLimiter {

    private final DoubleSupplier permitsPerSecondSupplier;
    private long nextAllowedNanos = 0L;

    public ConsumerRateLimiter(DoubleSupplier permitsPerSecondSupplier) {
        this.permitsPerSecondSupplier = permitsPerSecondSupplier;
    }

    public void acquire() throws InterruptedException {
        double rate = permitsPerSecondSupplier.getAsDouble();
        if (rate <= 0.0d) {
            return;
        }
        long intervalNanos = Math.max(1L, (long) (1_000_000_000.0d / rate));
        long waitNanos;
        synchronized (this) {
            long now = System.nanoTime();
            long target = nextAllowedNanos == 0L ? now : Math.max(now, nextAllowedNanos);
            nextAllowedNanos = target + intervalNanos;
            waitNanos = target - now;
        }
        if (waitNanos > 0L) {
            Thread.sleep(waitNanos / 1_000_000L, (int) (waitNanos % 1_000_000L));
        }
    }

    public synchronized void reset() {
        nextAllowedNanos = 0L;
    }
}
