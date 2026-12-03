package com.shangcheng.mall.audit.service;

import java.time.LocalDateTime;
import java.util.List;

import com.shangcheng.mall.audit.domain.AdminAuditLogEntity;
import com.shangcheng.mall.audit.mapper.AdminAuditLogMapper;
import com.shangcheng.mall.audit.web.AuditDtos;
import org.springframework.stereotype.Service;

@Service
public class AdminAuditQueryService {

    private static final int MAX_LIMIT = 200;

    private final AdminAuditLogMapper mapper;

    public AdminAuditQueryService(AdminAuditLogMapper mapper) {
        this.mapper = mapper;
    }

    public AuditDtos.AuditPageResponse search(Long actorUserId,
                                              String outcome,
                                              String pathPrefix,
                                              LocalDateTime from,
                                              LocalDateTime to,
                                              int offset,
                                              int limit) {
        int safeOffset = Math.max(offset, 0);
        int safeLimit = Math.min(Math.max(limit, 1), MAX_LIMIT);
        List<AdminAuditLogEntity> rows = mapper.search(actorUserId, outcome, pathPrefix, from, to,
                safeOffset, safeLimit);
        long total = mapper.count(actorUserId, outcome, pathPrefix, from, to);
        List<AuditDtos.AuditLogResponse> items = rows.stream().map(AdminAuditQueryService::toResponse).toList();
        return new AuditDtos.AuditPageResponse(total, safeOffset, safeLimit, items);
    }

    private static AuditDtos.AuditLogResponse toResponse(AdminAuditLogEntity entity) {
        return new AuditDtos.AuditLogResponse(
                entity.getId(),
                entity.getRequestId(),
                entity.getActorUserId(),
                entity.getActorUsername(),
                entity.getActorRole(),
                entity.getHttpMethod(),
                entity.getRequestPath(),
                entity.getPathPattern(),
                entity.getTargetRef(),
                entity.getOutcome(),
                entity.getHttpStatus() == null ? 0 : entity.getHttpStatus(),
                entity.getErrorCode(),
                entity.getClientIp(),
                entity.getDurationMs() == null ? 0L : entity.getDurationMs(),
                entity.getCreatedAt());
    }
}
