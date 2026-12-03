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

    /** 认证失败的具体原因，例如 TOKEN_EXPIRED 或 IDENTITY_NOT_LINKED。 */
    public static UserAuthException unauthorized(String code, String message) {
        return new UserAuthException(HttpStatus.UNAUTHORIZED, code, message);
    }

    public static UserAuthException forbidden(String message) {
        return new UserAuthException(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }

    public static UserAuthException forbidden(String code, String message) {
        return new UserAuthException(HttpStatus.FORBIDDEN, code, message);
    }
}
