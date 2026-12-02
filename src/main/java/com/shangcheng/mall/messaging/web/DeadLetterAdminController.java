package com.shangcheng.mall.messaging.web;

import java.util.List;

import com.shangcheng.mall.messaging.service.DeadLetterService;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.UserRole;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/dead-letters")
public class DeadLetterAdminController {

    private final DeadLetterService deadLetterService;
    private final AuthContext authContext;

    public DeadLetterAdminController(DeadLetterService deadLetterService, AuthContext authContext) {
        this.deadLetterService = deadLetterService;
        this.authContext = authContext;
    }

    @GetMapping
    public List<DeadLetterDtos.DeadLetterResponse> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String consumerGroup,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit) {
        authContext.requireRole(UserRole.ADMIN);
        return deadLetterService.list(status, consumerGroup, offset, limit);
    }

    @PostMapping("/{id}/replay")
    public DeadLetterDtos.ReplayResult replay(@PathVariable long id) {
        authContext.requireRole(UserRole.ADMIN);
        return deadLetterService.replayById(id);
    }

    @PostMapping("/replay-batch")
    public DeadLetterDtos.BatchReplayResponse replayBatch(
            @RequestBody(required = false) DeadLetterDtos.BatchReplayRequest request) {
        authContext.requireRole(UserRole.ADMIN);
        return deadLetterService.replayBatch(request);
    }
}
