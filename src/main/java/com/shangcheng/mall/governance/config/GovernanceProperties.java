package com.shangcheng.mall.governance.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "mall.governance")
public class GovernanceProperties {

    private final RateLimit rateLimit = new RateLimit();
    private final Lock lock = new Lock();

    public RateLimit getRateLimit() {
        return rateLimit;
    }

    public Lock getLock() {
        return lock;
    }

    public static class RateLimit {

        private volatile boolean enabled = true;
        private volatile String keyPrefix = "mall:ratelimit:";
        private final EndpointRule orderCreate = new EndpointRule(Duration.ofSeconds(60), 60, 120, 600);
        private final EndpointRule couponClaim = new EndpointRule(Duration.ofSeconds(60), 20, 60, 200);

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getKeyPrefix() {
            return keyPrefix;
        }

        public void setKeyPrefix(String keyPrefix) {
            this.keyPrefix = keyPrefix;
        }

        public EndpointRule getOrderCreate() {
            return orderCreate;
        }

        public EndpointRule getCouponClaim() {
            return couponClaim;
        }
    }

    public static class EndpointRule {

        private volatile Duration window;
        private volatile int userLimit;
        private volatile int ipLimit;
        private volatile int resourceLimit;

        public EndpointRule() {
            this(Duration.ofSeconds(60), 60, 120, 600);
        }

        public EndpointRule(Duration window, int userLimit, int ipLimit, int resourceLimit) {
            this.window = window;
            this.userLimit = userLimit;
            this.ipLimit = ipLimit;
            this.resourceLimit = resourceLimit;
        }

        public Duration getWindow() {
            return window;
        }

        public void setWindow(Duration window) {
            this.window = window;
        }

        public int getUserLimit() {
            return userLimit;
        }

        public void setUserLimit(int userLimit) {
            this.userLimit = userLimit;
        }

        public int getIpLimit() {
            return ipLimit;
        }

        public void setIpLimit(int ipLimit) {
            this.ipLimit = ipLimit;
        }

        public int getResourceLimit() {
            return resourceLimit;
        }

        public void setResourceLimit(int resourceLimit) {
            this.resourceLimit = resourceLimit;
        }
    }

    public static class Lock {

        private volatile String keyPrefix = "mall:lock:";
        private volatile boolean couponClaimEnabled = false;
        private volatile boolean orderCreateEnabled = false;
        private volatile Duration waitTime = Duration.ofMillis(500);
        private volatile Duration leaseTime = Duration.ofSeconds(5);

        public String getKeyPrefix() {
            return keyPrefix;
        }

        public void setKeyPrefix(String keyPrefix) {
            this.keyPrefix = keyPrefix;
        }

        public boolean isCouponClaimEnabled() {
            return couponClaimEnabled;
        }

        public void setCouponClaimEnabled(boolean couponClaimEnabled) {
            this.couponClaimEnabled = couponClaimEnabled;
        }

        public boolean isOrderCreateEnabled() {
            return orderCreateEnabled;
        }

        public void setOrderCreateEnabled(boolean orderCreateEnabled) {
            this.orderCreateEnabled = orderCreateEnabled;
        }

        public Duration getWaitTime() {
            return waitTime;
        }

        public void setWaitTime(Duration waitTime) {
            this.waitTime = waitTime;
        }

        public Duration getLeaseTime() {
            return leaseTime;
        }

        public void setLeaseTime(Duration leaseTime) {
            this.leaseTime = leaseTime;
        }
    }
}
