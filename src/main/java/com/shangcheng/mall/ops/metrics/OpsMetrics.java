package com.shangcheng.mall.ops.metrics;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.function.Supplier;

import com.shangcheng.mall.ops.mapper.OpsMetricsMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * 注册告警用指标。采集失败返回 NaN，Prometheus 侧按 no-data 告警处理，
 * 避免数据库短暂不可用时把上一次的旧值当成现状。
 */
@Component
public class OpsMetrics {

    private final OpsMetricsMapper metricsMapper;
    private final Clock clock;

    public OpsMetrics(OpsMetricsMapper metricsMapper, MeterRegistry registry, Clock clock) {
        this.metricsMapper = metricsMapper;
        this.clock = clock;
        gauge(registry, "mall.outbox.pending", metricsMapper::countPendingOutbox);
        gauge(registry, "mall.outbox.retrying", metricsMapper::countRetryingOutbox);
        gauge(registry, "mall.deadletter.open", metricsMapper::countOpenDeadLetters);
        gauge(registry, "mall.order.pending_payment", metricsMapper::countPendingPaymentOrders);
        Gauge.builder("mall.outbox.oldest.pending.age", this, OpsMetrics::oldestPendingAgeSeconds)
                .description("Age in seconds of the oldest undelivered outbox event")
                .register(registry);
    }

    private void gauge(MeterRegistry registry, String name, Supplier<Long> supplier) {
        Gauge.builder(name, supplier, value -> safe(value))
                .register(registry);
    }

    private double oldestPendingAgeSeconds() {
        try {
            LocalDateTime oldest = metricsMapper.oldestPendingDeliverAt();
            if (oldest == null) {
                return 0;
            }
            LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
            return Math.max(Duration.between(oldest, now).getSeconds(), 0);
        } catch (RuntimeException ex) {
            return Double.NaN;
        }
    }

    private static double safe(Supplier<Long> supplier) {
        try {
            Long value = supplier.get();
            return value == null ? Double.NaN : value.doubleValue();
        } catch (RuntimeException ex) {
            return Double.NaN;
        }
    }
}
