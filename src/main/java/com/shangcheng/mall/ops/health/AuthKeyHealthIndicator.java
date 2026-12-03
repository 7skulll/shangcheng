package com.shangcheng.mall.ops.health;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import com.shangcheng.mall.security.jwt.VerificationKeyRing;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * 暴露验签密钥的 kid 与退役时间，便于确认轮换是否已生效。
 * 退役时间已过但仍有流量使用该 kid 时，登录失败率会上升，可据此定位。
 */
@Component
public class AuthKeyHealthIndicator implements HealthIndicator {

    private final ObjectProvider<VerificationKeyRing> keyRingProvider;
    private final Clock clock;

    public AuthKeyHealthIndicator(ObjectProvider<VerificationKeyRing> keyRingProvider, Clock clock) {
        this.keyRingProvider = keyRingProvider;
        this.clock = clock;
    }

    @Override
    public Health health() {
        VerificationKeyRing keyRing = keyRingProvider.getIfAvailable();
        if (keyRing == null) {
            return Health.up().withDetail("mode", "disabled").build();
        }
        Instant now = clock.instant();
        Map<String, String> retirement = new LinkedHashMap<>();
        boolean anyExpired = false;
        for (Map.Entry<String, Instant> entry : keyRing.retireSchedule().entrySet()) {
            boolean retired = !now.isBefore(entry.getValue());
            retirement.put(entry.getKey(), (retired ? "retired@" : "activeUntil@") + entry.getValue());
            anyExpired |= retired;
        }
        Health.Builder builder = Health.up()
                .withDetail("keyIds", keyRing.keyIds())
                .withDetail("retirement", retirement);
        if (anyExpired) {
            builder.withDetail("note", "some key ids are already retired and should be removed from config");
        }
        return builder.build();
    }
}
