package com.shangcheng.mall.security.web;

import java.io.IOException;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.audit.domain.AuditEntry;
import com.shangcheng.mall.audit.service.AdminAuditRecorder;
import com.shangcheng.mall.audit.web.AuditRequestSupport;
import com.shangcheng.mall.security.jwt.JwtVerifier;
import com.shangcheng.mall.security.jwt.TokenClaims;
import com.shangcheng.mall.security.service.IdentityLinkService;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.domain.UserAuthException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 发布环境的 Bearer 认证入口。请求未带令牌时保持匿名，由各接口的
 * {@code requireCurrentUser} 决定是否返回 401；带了令牌但校验失败则立即 401，
 * 避免无效凭据被当作匿名请求继续执行。
 */
@Component
@Profile("!dev & !test")
@ConditionalOnProperty(name = "mall.auth.mode", havingValue = "jwt")
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthFilter.class);

    private static final String BEARER_PREFIX = "Bearer ";

    private static final String ADMIN_PATH_PREFIX = "/api/v1/admin";

    private final JwtVerifier verifier;
    private final IdentityLinkService identityLinkService;
    private final JwtAuthContext authContext;
    private final AdminAuditRecorder auditRecorder;
    private final ObjectMapper objectMapper;

    public JwtAuthFilter(JwtVerifier verifier,
                         IdentityLinkService identityLinkService,
                         JwtAuthContext authContext,
                         AdminAuditRecorder auditRecorder,
                         ObjectMapper objectMapper) {
        this.verifier = verifier;
        this.identityLinkService = identityLinkService;
        this.authContext = authContext;
        this.auditRecorder = auditRecorder;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        long startNanos = System.nanoTime();
        if (header != null) {
            try {
                authenticate(header);
            } catch (UserAuthException ex) {
                log.debug("Rejected bearer token: {}", ex.getCode());
                auditRejectedAdminCall(request, ex, startNanos);
                writeError(response, ex);
                return;
            }
        }
        try {
            filterChain.doFilter(request, response);
        } finally {
            authContext.clear();
            MDC.remove("userId");
        }
    }

    /**
     * 拦截器只在请求进入 MVC 后生效，被认证拦下的后台调用需要在这里补记，
     * 否则针对管理端口的凭据猜测不会留下任何痕迹。
     */
    private void auditRejectedAdminCall(HttpServletRequest request, UserAuthException ex, long startNanos) {
        String path = request.getRequestURI();
        if (path == null || !path.startsWith(ADMIN_PATH_PREFIX)) {
            return;
        }
        auditRecorder.record(new AuditEntry(
                AuditRequestSupport.requestId(request),
                null,
                null,
                null,
                request.getMethod(),
                path,
                null,
                request.getQueryString(),
                null,
                AuditEntry.DENIED,
                ex.getStatus().value(),
                ex.getCode(),
                AuditRequestSupport.clientIp(request),
                request.getHeader(HttpHeaders.USER_AGENT),
                (System.nanoTime() - startNanos) / 1_000_000,
                null));
    }

    private void authenticate(String header) {
        if (!header.startsWith(BEARER_PREFIX)) {
            throw UserAuthException.unauthorized("AUTH_SCHEME_UNSUPPORTED", "Only Bearer authentication is supported");
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        TokenClaims claims = verifier.verify(token);
        AuthenticatedUser user = identityLinkService.resolve(claims);
        authContext.setCurrentUser(user);
        MDC.put("userId", Long.toString(user.userId()));
    }

    private void writeError(HttpServletResponse response, UserAuthException ex) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        // 只清缓冲区，保留 RequestIdFilter 写入的 X-Request-Id，便于客户端与日志对齐
        response.resetBuffer();
        response.setStatus(ex.getStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        if (ex.getStatus().value() == HttpServletResponse.SC_UNAUTHORIZED) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE,
                    "Bearer error=\"invalid_token\", error_description=\"" + ex.getCode() + "\"");
        }
        objectMapper.writeValue(response.getOutputStream(),
                Map.of("code", ex.getCode(), "message", ex.getMessage()));
    }
}
