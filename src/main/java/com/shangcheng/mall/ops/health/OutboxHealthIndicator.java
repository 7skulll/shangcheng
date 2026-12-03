package com.shangcheng.mall.ops.health;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import com.shangcheng.mall.ops.mapper.OpsMetricsMapper;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * 报告 Outbox 积压与死信数量。这里不把积压判为 DOWN：数据库可用时应用仍能接单，
 * 积压应通过告警阈值处理，避免健康检查直接摘流量造成更大的堆积。
 */
@Component
public class OutboxHealthIndicator implements HealthIndicator {

    private final OpsMetricsMapper metricsMapper;
    private final Clock clock;

    public OutboxHealthIndicator(OpsMetricsMapper metricsMapper, Clock clock) {
        this.metricsMapper = metricsMapper;
        this.clock = clock;
    }

    @Override
    public Health health() {
        try {
            long pending = metricsMapper.countPendingOutbox();
            long retrying = metricsMapper.countRetryingOutbox();
            long openDeadLetters = metricsMapper.countOpenDeadLetters();
            LocalDateTime oldest = metricsMapper.oldestPendingDeliverAt();

            Health.Builder builder = Health.up()
                    .withDetail("pendingEvents", pending)
                    .withDetail("retryingEvents", retrying)
                    .withDetail("openDeadLetters", openDeadLetters);
            if (oldest == null) {
                return builder.withDetail("oldestPendingAgeSeconds", 0).build();
            }
            LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
            long ageSeconds = Math.max(Duration.between(oldest, now).toSeconds(), 0);
            return builder.withDetail("oldestPendingAgeSeconds", ageSeconds).build();
        } catch (RuntimeException ex) {
            return Health.down(ex).build();
        }
    }
}
