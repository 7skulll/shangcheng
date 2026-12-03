package com.shangcheng.mall.messaging.domain;

import org.springframework.http.HttpStatus;

public class MessagingException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public MessagingException(HttpStatus status, String code, String message) {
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

    public static MessagingException notFound(String code, String message) {
        return new MessagingException(HttpStatus.NOT_FOUND, code, message);
    }

    public static MessagingException badRequest(String code, String message) {
        return new MessagingException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static MessagingException conflict(String code, String message) {
        return new MessagingException(HttpStatus.CONFLICT, code, message);
    }
}
