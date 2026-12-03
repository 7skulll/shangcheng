package com.shangcheng.mall.audit.web;

import java.time.LocalDateTime;

import com.shangcheng.mall.audit.service.AdminAuditQueryService;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.UserRole;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/audit-logs")
public class AdminAuditController {

    private final AdminAuditQueryService queryService;
    private final AuthContext authContext;

    public AdminAuditController(AdminAuditQueryService queryService, AuthContext authContext) {
        this.queryService = queryService;
        this.authContext = authContext;
    }

    @GetMapping
    public AuditDtos.AuditPageResponse search(
            @RequestParam(required = false) Long actorUserId,
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) String pathPrefix,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit) {
        authContext.requireRole(UserRole.ADMIN);
        return queryService.search(actorUserId, outcome, pathPrefix, from, to, offset, limit);
    }
}
