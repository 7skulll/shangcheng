package com.shangcheng.mall.user.dev;

import java.io.IOException;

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
    private final DevAuthContext authContext;

    public DevAuthFilter(DevAuthTokenService tokenService, DevAuthContext authContext) {
        this.tokenService = tokenService;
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
                tokenService.resolveToken(token).ifPresent(authContext::setCurrentUser);
            }
            filterChain.doFilter(request, response);
        } finally {
            authContext.clear();
        }
    }
}
