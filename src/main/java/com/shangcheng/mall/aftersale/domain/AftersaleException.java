package com.shangcheng.mall.aftersale.domain;

import org.springframework.http.HttpStatus;

public class AftersaleException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public AftersaleException(HttpStatus status, String code, String message) {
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

    public static AftersaleException badRequest(String code, String message) {
        return new AftersaleException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static AftersaleException forbidden(String code, String message) {
        return new AftersaleException(HttpStatus.FORBIDDEN, code, message);
    }

    public static AftersaleException notFound(String code, String message) {
        return new AftersaleException(HttpStatus.NOT_FOUND, code, message);
    }

    public static AftersaleException conflict(String code, String message) {
        return new AftersaleException(HttpStatus.CONFLICT, code, message);
    }

    public static AftersaleException unavailable(String code, String message) {
        return new AftersaleException(HttpStatus.SERVICE_UNAVAILABLE, code, message);
    }
}
