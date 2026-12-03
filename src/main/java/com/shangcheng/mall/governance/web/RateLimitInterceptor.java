package com.shangcheng.mall.governance.web;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.shangcheng.mall.governance.config.GovernanceProperties;
import com.shangcheng.mall.governance.domain.RateLimitExceededException;
import com.shangcheng.mall.governance.ratelimit.RateLimitDecision;
import com.shangcheng.mall.governance.ratelimit.RateLimitDimension;
import com.shangcheng.mall.governance.ratelimit.SlidingWindowRateLimiter;
import com.shangcheng.mall.user.api.AuthContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private static final Pattern COUPON_CLAIM_PATH = Pattern.compile("^/api/v1/coupons/campaigns/([^/]+)/claim$");
    private static final String ORDERS_PATH = "/api/v1/orders";

    private final GovernanceProperties properties;
    private final SlidingWindowRateLimiter rateLimiter;
    private final AuthContext authContext;

    public RateLimitInterceptor(GovernanceProperties properties,
                                SlidingWindowRateLimiter rateLimiter,
                                AuthContext authContext) {
        this.properties = properties;
        this.rateLimiter = rateLimiter;
        this.authContext = authContext;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!properties.getRateLimit().isEnabled()) {
            return true;
        }
        if (!HttpMethod.POST.matches(request.getMethod())) {
            return true;
        }

        String uri = request.getRequestURI();
        if (ORDERS_PATH.equals(uri)) {
            String resource = request.getHeader("X-RateLimit-Resource");
            if (resource == null || resource.isBlank()) {
                resource = "orders";
            }
            enforce("order-create", resource.trim(), properties.getRateLimit().getOrderCreate(), request);
            return true;
        }

        Matcher claimMatcher = COUPON_CLAIM_PATH.matcher(uri);
        if (claimMatcher.matches()) {
            String campaignId = claimMatcher.group(1);
            enforce("coupon-claim", "campaign:" + campaignId, properties.getRateLimit().getCouponClaim(), request);
            return true;
        }

        return true;
    }

    private void enforce(String endpointName,
                         String resourceKey,
                         GovernanceProperties.EndpointRule rule,
                         HttpServletRequest request) {
        String prefix = properties.getRateLimit().getKeyPrefix() + endpointName + ":";
        String userId = resolveUserKey(request);
        String clientIp = resolveClientIp(request);

        List<RateLimitDimension> dimensions = new ArrayList<>(3);
        if (rule.getUserLimit() > 0) {
            dimensions.add(new RateLimitDimension("user", prefix + "user:" + userId, rule.getUserLimit()));
        }
        if (rule.getIpLimit() > 0) {
            dimensions.add(new RateLimitDimension("ip", prefix + "ip:" + clientIp, rule.getIpLimit()));
        }
        if (rule.getResourceLimit() > 0) {
            dimensions.add(new RateLimitDimension("resource", prefix + "res:" + resourceKey, rule.getResourceLimit()));
        }

        RateLimitDecision decision = rateLimiter.tryAcquire(dimensions, rule.getWindow());
        if (!decision.allowed()) {
            throw new RateLimitExceededException(decision.blockedDimension(), decision.retryAfterSeconds());
        }
    }

    private String resolveUserKey(HttpServletRequest request) {
        return authContext.currentUser()
                .map(u -> String.valueOf(u.userId()))
                .orElseGet(() -> {
                    String testHeader = request.getHeader("X-Test-User-Id");
                    return (testHeader != null && !testHeader.isBlank()) ? testHeader.trim() : "anon";
                });
    }

    private static String resolveClientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            return (comma > 0 ? xff.substring(0, comma) : xff).trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        String remote = request.getRemoteAddr();
        return (remote == null || remote.isBlank()) ? "unknown" : remote;
    }
}
