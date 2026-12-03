package com.shangcheng.mall.audit.web;

import java.util.Map;

import com.shangcheng.mall.audit.domain.AuditEntry;
import com.shangcheng.mall.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.servlet.HandlerMapping;

/** 从请求中提取审计需要的公共字段，避免过滤器和拦截器各写一套。 */
public final class AuditRequestSupport {

    private AuditRequestSupport() {
    }

    public static String requestId(HttpServletRequest request) {
        Object value = request.getAttribute(RequestIdFilter.ATTRIBUTE);
        return value == null ? null : value.toString();
    }

    public static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma < 0 ? forwarded : forwarded.substring(0, comma)).trim();
        }
        return request.getRemoteAddr();
    }

    public static String pathPattern(HttpServletRequest request) {
        Object value = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        return value == null ? null : value.toString();
    }

    /** 把路径变量拼成 orderNo=SC...,aftersaleNo=AS... 形式，便于按业务单据检索。 */
    @SuppressWarnings("unchecked")
    public static String targetRef(HttpServletRequest request) {
        Object value = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (!(value instanceof Map<?, ?> variables) || variables.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        ((Map<String, String>) variables).forEach((key, item) -> {
            if (!sb.isEmpty()) {
                sb.append(',');
            }
            sb.append(key).append('=').append(item);
        });
        return sb.toString();
    }

    public static String outcome(int status) {
        if (status == 401 || status == 403) {
            return AuditEntry.DENIED;
        }
        return status >= 400 ? AuditEntry.FAILURE : AuditEntry.SUCCESS;
    }
}
