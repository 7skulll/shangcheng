package com.shangcheng.mall.user.domain;

import org.springframework.http.HttpStatus;

public class UserAuthException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public UserAuthException(HttpStatus status, String code, String message) {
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

    public static UserAuthException unauthorized(String message) {
        return new UserAuthException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", message);
    }

    public static UserAuthException forbidden(String message) {
        return new UserAuthException(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }
}
