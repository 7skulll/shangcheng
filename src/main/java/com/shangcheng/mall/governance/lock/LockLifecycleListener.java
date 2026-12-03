package com.shangcheng.mall.governance.lock;

public interface LockLifecycleListener {

    default void onLockAcquired(String lockKey) {
    }

    default void onLockReleased(String lockKey, boolean heldAtRelease) {
    }
}
