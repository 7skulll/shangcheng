package com.shangcheng.mall.coupon.web;

import java.util.Map;

import com.shangcheng.mall.coupon.domain.CouponException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class CouponExceptionHandler {

    @ExceptionHandler(CouponException.class)
    public ResponseEntity<Map<String, String>> handleCouponException(CouponException ex) {
        return ResponseEntity.status(ex.getStatus())
                .body(Map.of("code", ex.getCode(), "message", ex.getMessage()));
    }
}
