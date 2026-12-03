package com.shangcheng.mall.governance.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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
import org.springframework.util.NumberUtils;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private static final String COUPON_CLAIM_PATH = "/api/v1/coupons/campaigns/{campaignId}/claim";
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

        Object matchedPath = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (ORDERS_PATH.equals(matchedPath)) {
            enforce("order-create", "orders", properties.getRateLimit().getOrderCreate(), request);
        } else if (COUPON_CLAIM_PATH.equals(matchedPath)) {
            enforce("coupon-claim", campaignResource(request), properties.getRateLimit().getCouponClaim(), request);
        }

        return true;
    }

    private void enforce(String endpointName,
                         String resourceKey,
                         GovernanceProperties.EndpointRule rule,
                         HttpServletRequest request) {
        String prefix = properties.getRateLimit().getKeyPrefix() + endpointName + ":";
        String userId = authContext.currentUser().map(user -> Long.toString(user.userId())).orElse("anon");
        String clientIp = resolveClientIp(request);

        List<RateLimitDimension> dimensions = new ArrayList<>(3);
        if (rule.getUserLimit() > 0) {
            dimensions.add(new RateLimitDimension("user", prefix + "user:" + userId, rule.getUserLimit()));
        }
        if (rule.getIpLimit() > 0) {
            dimensions.add(new RateLimitDimension("ip", prefix + "ip:" + clientIp, rule.getIpLimit()));
        }
        if (resourceKey != null && rule.getResourceLimit() > 0) {
            dimensions.add(new RateLimitDimension("resource", prefix + "res:" + resourceKey, rule.getResourceLimit()));
        }

        RateLimitDecision decision = rateLimiter.tryAcquire(dimensions, rule.getWindow());
        if (!decision.allowed()) {
            throw new RateLimitExceededException(decision.blockedDimension(), decision.retryAfterSeconds());
        }
    }

    private static String campaignResource(HttpServletRequest request) {
        Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (variables instanceof Map<?, ?> pathVariables
                && pathVariables.get("campaignId") instanceof String campaignId) {
            try {
                // Match Spring MVC's conversion of the controller's long campaignId.
                return "campaign:" + NumberUtils.parseNumber(campaignId, Long.class);
            } catch (NumberFormatException ex) {
                // Leave the invalid path variable to MVC's argument error handling.
                return null;
            }
        }
        return null;
    }

    private static String resolveClientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        return (remote == null || remote.isBlank()) ? "unknown" : remote;
    }
}
