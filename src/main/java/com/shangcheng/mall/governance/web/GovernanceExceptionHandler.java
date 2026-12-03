package com.shangcheng.mall.governance.web;

import java.util.Map;

import com.shangcheng.mall.governance.domain.ConcurrencyBusyException;
import com.shangcheng.mall.governance.domain.RateLimitExceededException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GovernanceExceptionHandler {

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<Map<String, Object>> handleRateLimitExceeded(RateLimitExceededException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .body(Map.of(
                        "code", "RATE_LIMITED",
                        "dimension", ex.getDimension(),
                        "retryAfterSeconds", ex.getRetryAfterSeconds(),
                        "message", ex.getMessage()));
    }

    @ExceptionHandler(ConcurrencyBusyException.class)
    public ResponseEntity<Map<String, Object>> handleConcurrencyBusy(ConcurrencyBusyException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .body(Map.of(
                        "code", "LOCK_BUSY",
                        "retryAfterSeconds", ex.getRetryAfterSeconds(),
                        "message", ex.getMessage()));
    }
}
