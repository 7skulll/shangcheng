package com.shangcheng.mall.review.domain;

import org.springframework.http.HttpStatus;

public class ReviewException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ReviewException(HttpStatus status, String code, String message) {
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

    public static ReviewException forbidden(String code, String message) {
        return new ReviewException(HttpStatus.FORBIDDEN, code, message);
    }

    public static ReviewException notFound(String code, String message) {
        return new ReviewException(HttpStatus.NOT_FOUND, code, message);
    }

    public static ReviewException conflict(String code, String message) {
        return new ReviewException(HttpStatus.CONFLICT, code, message);
    }

    public static ReviewException unavailable(String code, String message) {
        return new ReviewException(HttpStatus.SERVICE_UNAVAILABLE, code, message);
    }
}
