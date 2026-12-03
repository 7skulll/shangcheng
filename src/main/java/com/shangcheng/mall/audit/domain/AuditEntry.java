package com.shangcheng.mall.audit.domain;

import java.time.LocalDateTime;

/** 一条待落库的管理端操作记录，字段已脱敏并截断。 */
public record AuditEntry(String requestId,
                         Long actorUserId,
                         String actorUsername,
                         String actorRole,
                         String httpMethod,
                         String requestPath,
                         String pathPattern,
                         String queryString,
                         String targetRef,
                         String outcome,
                         int httpStatus,
                         String errorCode,
                         String clientIp,
                         String userAgent,
                         long durationMs,
                         LocalDateTime occurredAt) {

    public static final String SUCCESS = "SUCCESS";
    public static final String FAILURE = "FAILURE";
    public static final String DENIED = "DENIED";
}
