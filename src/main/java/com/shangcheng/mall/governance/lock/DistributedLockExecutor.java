package com.shangcheng.mall.governance.lock;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import com.shangcheng.mall.governance.config.GovernanceProperties;
import com.shangcheng.mall.governance.domain.ConcurrencyBusyException;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class DistributedLockExecutor {

    private static final Logger log = LoggerFactory.getLogger(DistributedLockExecutor.class);

    private final RedissonClient redissonClient;
    private final GovernanceProperties properties;
    private final AtomicReference<LockLifecycleListener> lifecycleListener = new AtomicReference<>();

    public DistributedLockExecutor(RedissonClient redissonClient, GovernanceProperties properties) {
        this.redissonClient = redissonClient;
        this.properties = properties;
    }

    public void setLifecycleListener(LockLifecycleListener listener) {
        lifecycleListener.set(listener);
    }

    public <T> T executeWithLock(String rawKey, boolean enabled, Supplier<T> action) {
        if (!enabled) {
            return action.get();
        }
        return executeWithOrderedLocks(List.of(rawKey), true, action);
    }

    public <T> T executeWithOrderedLocks(List<String> sortedRawKeys, boolean enabled, Supplier<T> action) {
        if (!enabled || sortedRawKeys == null || sortedRawKeys.isEmpty()) {
            return action.get();
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "DistributedLockExecutor must be invoked OUTSIDE @Transactional boundaries");
        }

        String prefix = properties.getLock().getKeyPrefix();
        long waitMs = Math.max(0L, properties.getLock().getWaitTime().toMillis());
        long leaseMs = properties.getLock().getLeaseTime().toMillis();

        List<String> fullKeys = sortedRawKeys.stream().distinct().sorted().map(k -> prefix + k).toList();
        List<RLock> acquiredLocks = new ArrayList<>(fullKeys.size());
        List<String> acquiredKeys = new ArrayList<>(fullKeys.size());

        try {
            for (String fullKey : fullKeys) {
                RLock lock = redissonClient.getLock(fullKey);
                boolean acquired = acquireSingle(lock, waitMs, leaseMs);
                if (!acquired) {
                    throw new ConcurrencyBusyException(fullKey, 1L);
                }
                acquiredLocks.add(lock);
                acquiredKeys.add(fullKey);
                LockLifecycleListener listener = lifecycleListener.get();
                if (listener != null) {
                    listener.onLockAcquired(fullKey);
                }
            }
            return action.get();
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new ConcurrencyBusyException(fullKeys.get(0), 1L);
        } finally {
            for (int i = acquiredLocks.size() - 1; i >= 0; i--) {
                RLock lock = acquiredLocks.get(i);
                String fullKey = acquiredKeys.get(i);
                boolean held = false;
                try {
                    held = lock.isHeldByCurrentThread();
                    if (held) {
                        lock.unlock();
                    } else {
                        log.warn("Redisson lock expired before release: key={}", fullKey);
                    }
                } catch (IllegalMonitorStateException ex) {
                    held = false;
                    log.warn("Redisson lock was no longer held on unlock: key={}", fullKey);
                } finally {
                    LockLifecycleListener listener = lifecycleListener.get();
                    if (listener != null) {
                        listener.onLockReleased(fullKey, held);
                    }
                }
            }
        }
    }

    private static boolean acquireSingle(RLock lock, long waitMs, long leaseMs) throws InterruptedException {
        if (leaseMs > 0L) {
            return lock.tryLock(waitMs, leaseMs, TimeUnit.MILLISECONDS);
        }
        return lock.tryLock(waitMs, -1L, TimeUnit.MILLISECONDS);
    }
}
