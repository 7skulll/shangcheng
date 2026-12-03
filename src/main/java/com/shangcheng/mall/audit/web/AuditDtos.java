package com.shangcheng.mall.audit.web;

import java.time.LocalDateTime;
import java.util.List;

public final class AuditDtos {

    private AuditDtos() {
    }

    public record AuditLogResponse(long id,
                                   String requestId,
                                   Long actorUserId,
                                   String actorUsername,
                                   String actorRole,
                                   String httpMethod,
                                   String requestPath,
                                   String pathPattern,
                                   String targetRef,
                                   String outcome,
                                   int httpStatus,
                                   String errorCode,
                                   String clientIp,
                                   long durationMs,
                                   LocalDateTime createdAt) {
    }

    public record AuditPageResponse(long total, int offset, int limit, List<AuditLogResponse> items) {
    }
}
