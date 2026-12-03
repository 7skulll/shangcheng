package com.shangcheng.mall.audit.service;

import java.time.LocalDateTime;

import com.shangcheng.mall.audit.domain.AdminAuditLogEntity;
import com.shangcheng.mall.audit.domain.AuditEntry;
import com.shangcheng.mall.audit.mapper.AdminAuditLogMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 审计写入单独成事务，业务事务回滚也保留失败记录。 */
@Service
public class AdminAuditWriter {

    private final AdminAuditLogMapper mapper;

    public AdminAuditWriter(AdminAuditLogMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void write(AuditEntry entry) {
        AdminAuditLogEntity entity = new AdminAuditLogEntity();
        entity.setRequestId(entry.requestId());
        entity.setActorUserId(entry.actorUserId());
        entity.setActorUsername(entry.actorUsername());
        entity.setActorRole(entry.actorRole());
        entity.setHttpMethod(entry.httpMethod());
        entity.setRequestPath(entry.requestPath());
        entity.setPathPattern(entry.pathPattern());
        entity.setQueryString(entry.queryString());
        entity.setTargetRef(entry.targetRef());
        entity.setOutcome(entry.outcome());
        entity.setHttpStatus(entry.httpStatus());
        entity.setErrorCode(entry.errorCode());
        entity.setClientIp(entry.clientIp());
        entity.setUserAgent(entry.userAgent());
        entity.setDurationMs(entry.durationMs());
        entity.setCreatedAt(entry.occurredAt() == null ? LocalDateTime.now() : entry.occurredAt());
        mapper.insert(entity);
    }
}
