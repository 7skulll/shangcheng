package com.shangcheng.mall.messaging.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "mall.messaging")
public class MessagingProperties {

    private String orderExpiryTopic = "mall_order_expiry_delay";
    private String orderExpiryConsumerGroup = "mall_order_expiry_delay_group";
    private volatile boolean relayEnabled = true;
    private boolean consumerEnabled = true;
    private volatile boolean scanEnabled = true;
    private int relayBatchSize = 50;
    private Duration relayInitialBackoff = Duration.ofSeconds(2);
    private Duration relayMaxBackoff = Duration.ofSeconds(60);
    private Duration relayFixedDelay = Duration.ofSeconds(2);
    private int scanBatchSize = 100;
    private Duration scanFixedDelay = Duration.ofSeconds(10);
    private Duration consumerAwaitDuration = Duration.ofSeconds(5);
    private Duration consumerInvisibleDuration = Duration.ofSeconds(30);
    private Duration rocketmqRequestTimeout = Duration.ofSeconds(5);

    public String getOrderExpiryTopic() {
        return orderExpiryTopic;
    }

    public void setOrderExpiryTopic(String orderExpiryTopic) {
        this.orderExpiryTopic = orderExpiryTopic;
    }

    public String getOrderExpiryConsumerGroup() {
        return orderExpiryConsumerGroup;
    }

    public void setOrderExpiryConsumerGroup(String orderExpiryConsumerGroup) {
        this.orderExpiryConsumerGroup = orderExpiryConsumerGroup;
    }

    public boolean isRelayEnabled() {
        return relayEnabled;
    }

    public void setRelayEnabled(boolean relayEnabled) {
        this.relayEnabled = relayEnabled;
    }

    public boolean isConsumerEnabled() {
        return consumerEnabled;
    }

    public void setConsumerEnabled(boolean consumerEnabled) {
        this.consumerEnabled = consumerEnabled;
    }

    public boolean isScanEnabled() {
        return scanEnabled;
    }

    public void setScanEnabled(boolean scanEnabled) {
        this.scanEnabled = scanEnabled;
    }

    public int getRelayBatchSize() {
        return relayBatchSize;
    }

    public void setRelayBatchSize(int relayBatchSize) {
        this.relayBatchSize = relayBatchSize;
    }

    public Duration getRelayInitialBackoff() {
        return relayInitialBackoff;
    }

    public void setRelayInitialBackoff(Duration relayInitialBackoff) {
        this.relayInitialBackoff = relayInitialBackoff;
    }

    public Duration getRelayMaxBackoff() {
        return relayMaxBackoff;
    }

    public void setRelayMaxBackoff(Duration relayMaxBackoff) {
        this.relayMaxBackoff = relayMaxBackoff;
    }

    public Duration getRelayFixedDelay() {
        return relayFixedDelay;
    }

    public void setRelayFixedDelay(Duration relayFixedDelay) {
        this.relayFixedDelay = relayFixedDelay;
    }

    public int getScanBatchSize() {
        return scanBatchSize;
    }

    public void setScanBatchSize(int scanBatchSize) {
        this.scanBatchSize = scanBatchSize;
    }

    public Duration getScanFixedDelay() {
        return scanFixedDelay;
    }

    public void setScanFixedDelay(Duration scanFixedDelay) {
        this.scanFixedDelay = scanFixedDelay;
    }

    public Duration getConsumerAwaitDuration() {
        return consumerAwaitDuration;
    }

    public void setConsumerAwaitDuration(Duration consumerAwaitDuration) {
        this.consumerAwaitDuration = consumerAwaitDuration;
    }

    public Duration getConsumerInvisibleDuration() {
        return consumerInvisibleDuration;
    }

    public void setConsumerInvisibleDuration(Duration consumerInvisibleDuration) {
        this.consumerInvisibleDuration = consumerInvisibleDuration;
    }

    public Duration getRocketmqRequestTimeout() {
        return rocketmqRequestTimeout;
    }

    public void setRocketmqRequestTimeout(Duration rocketmqRequestTimeout) {
        this.rocketmqRequestTimeout = rocketmqRequestTimeout;
    }
}
