package com.shangcheng.mall.audit.web;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import com.shangcheng.mall.audit.domain.AuditEntry;
import com.shangcheng.mall.audit.service.AdminAuditRecorder;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.domain.UserAuthException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 记录 /api/v1/admin/** 的每一次调用，包含被拒绝的越权尝试。
 * 记录在 afterCompletion 阶段写入，此时业务事务已结束，失败与回滚都能留下痕迹。
 */
@Component
public class AdminAuditInterceptor implements HandlerInterceptor {

    private static final String START_NANOS = AdminAuditInterceptor.class.getName() + ".startNanos";
    private static final String ACTOR = AdminAuditInterceptor.class.getName() + ".actor";

    private final AdminAuditRecorder recorder;
    private final AuthContext authContext;
    private final Clock clock;

    public AdminAuditInterceptor(AdminAuditRecorder recorder, AuthContext authContext, Clock clock) {
        this.recorder = recorder;
        this.authContext = authContext;
        this.clock = clock;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        request.setAttribute(START_NANOS, System.nanoTime());
        request.setAttribute(ACTOR, authContext.currentUser().orElse(null));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request,
                                HttpServletResponse response,
                                Object handler,
                                Exception ex) {
        Object start = request.getAttribute(START_NANOS);
        long durationMs = start instanceof Long nanos ? (System.nanoTime() - nanos) / 1_000_000 : 0L;
        AuthenticatedUser actor = request.getAttribute(ACTOR) instanceof AuthenticatedUser user ? user : null;
        int status = response.getStatus();

        recorder.record(new AuditEntry(
                AuditRequestSupport.requestId(request),
                actor == null ? null : actor.userId(),
                actor == null ? null : actor.username(),
                actor == null ? null : actor.role().name(),
                request.getMethod(),
                request.getRequestURI(),
                AuditRequestSupport.pathPattern(request),
                request.getQueryString(),
                AuditRequestSupport.targetRef(request),
                AuditRequestSupport.outcome(status),
                status,
                errorCode(ex),
                AuditRequestSupport.clientIp(request),
                request.getHeader("User-Agent"),
                durationMs,
                LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)));
    }

    private static String errorCode(Exception ex) {
        if (ex instanceof UserAuthException authException) {
            return authException.getCode();
        }
        return ex == null ? null : ex.getClass().getSimpleName();
    }
}
