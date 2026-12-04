package com.shangcheng.mall.user.dev;

import java.io.IOException;
import java.util.Optional;

import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.auth.UserSessionService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Profile({"dev", "test"})
@Component
public class DevAuthFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final DevAuthTokenService tokenService;
    private final UserSessionService sessionService;
    private final DevAuthContext authContext;

    public DevAuthFilter(DevAuthTokenService tokenService,
                         UserSessionService sessionService,
                         DevAuthContext authContext) {
        this.tokenService = tokenService;
        this.sessionService = sessionService;
        this.authContext = authContext;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            String header = request.getHeader(HttpHeaders.AUTHORIZATION);
            if (header != null && header.startsWith(BEARER_PREFIX)) {
                String token = header.substring(BEARER_PREFIX.length()).trim();
                Optional<AuthenticatedUser> resolved = tokenService.resolveToken(token)
                        .or(() -> sessionService.resolveSession(token));
                resolved.ifPresent(authContext::setCurrentUser);
            }
            filterChain.doFilter(request, response);
        } finally {
            authContext.clear();
        }
    }
}
