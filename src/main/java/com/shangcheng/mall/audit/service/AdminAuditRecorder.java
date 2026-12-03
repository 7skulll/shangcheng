package com.shangcheng.mall.audit.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

import com.shangcheng.mall.audit.domain.AuditEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 审计记录入口。审计失败不能影响响应，也不能让业务事务回滚，
 * 因此这里吞掉异常并留下错误日志，由监控对 mall.audit.write.failure 计数告警。
 */
@Service
public class AdminAuditRecorder {

    private static final Logger log = LoggerFactory.getLogger(AdminAuditRecorder.class);

    private static final int MAX_PATH = 255;
    private static final int MAX_QUERY = 512;
    private static final int MAX_TARGET = 255;
    private static final int MAX_AGENT = 255;
    private static final int MAX_IP = 64;
    private static final int MAX_ID = 64;

    private static final String[] SENSITIVE_KEYWORDS = {
            "token", "password", "passwd", "secret", "sign", "signature", "key", "authorization"
    };

    private final AdminAuditWriter writer;
    private final Clock clock;

    public AdminAuditRecorder(AdminAuditWriter writer, Clock clock) {
        this.writer = writer;
        this.clock = clock;
    }

    public void record(AuditEntry raw) {
        AuditEntry entry = sanitize(raw);
        try {
            writer.write(entry);
        } catch (RuntimeException ex) {
            log.error("Failed to persist admin audit entry: path={}, outcome={}",
                    entry.requestPath(), entry.outcome(), ex);
        }
    }

    private AuditEntry sanitize(AuditEntry raw) {
        return new AuditEntry(
                truncate(raw.requestId(), MAX_ID),
                raw.actorUserId(),
                truncate(raw.actorUsername(), MAX_ID),
                truncate(raw.actorRole(), 32),
                truncate(raw.httpMethod(), 8),
                truncate(raw.requestPath(), MAX_PATH),
                truncate(raw.pathPattern(), MAX_PATH),
                redactQuery(raw.queryString()),
                truncate(raw.targetRef(), MAX_TARGET),
                raw.outcome(),
                raw.httpStatus(),
                truncate(raw.errorCode(), MAX_ID),
                truncate(raw.clientIp(), MAX_IP),
                truncate(raw.userAgent(), MAX_AGENT),
                raw.durationMs(),
                LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
    }

    /** 查询串里的凭据类参数一律替换为 ***，其余保留用于定位操作对象。 */
    static String redactQuery(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        Map<String, String> kept = new LinkedHashMap<>();
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            kept.put(key, isSensitive(key) ? "***" : value);
        }
        StringBuilder sb = new StringBuilder();
        kept.forEach((key, value) -> {
            if (!sb.isEmpty()) {
                sb.append('&');
            }
            sb.append(key).append('=').append(value);
        });
        return truncate(sb.toString(), MAX_QUERY);
    }

    private static boolean isSensitive(String key) {
        String lower = key.toLowerCase();
        for (String keyword : SENSITIVE_KEYWORDS) {
            if (lower.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
