package com.shangcheng.mall.coupon.domain;

import org.springframework.http.HttpStatus;

public class CouponException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public CouponException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public static CouponException badRequest(String code, String message) {
        return new CouponException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static CouponException notFound(String code, String message) {
        return new CouponException(HttpStatus.NOT_FOUND, code, message);
    }

    public static CouponException forbidden(String code, String message) {
        return new CouponException(HttpStatus.FORBIDDEN, code, message);
    }

    public static CouponException conflict(String code, String message) {
        return new CouponException(HttpStatus.CONFLICT, code, message);
    }
}
