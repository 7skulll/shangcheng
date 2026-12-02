package com.shangcheng.mall.fulfillment.domain;

import org.springframework.http.HttpStatus;

public class FulfillmentException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public FulfillmentException(HttpStatus status, String code, String message) {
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

    public static FulfillmentException badRequest(String code, String message) {
        return new FulfillmentException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static FulfillmentException forbidden(String code, String message) {
        return new FulfillmentException(HttpStatus.FORBIDDEN, code, message);
    }

    public static FulfillmentException notFound(String code, String message) {
        return new FulfillmentException(HttpStatus.NOT_FOUND, code, message);
    }

    public static FulfillmentException conflict(String code, String message) {
        return new FulfillmentException(HttpStatus.CONFLICT, code, message);
    }

    public static FulfillmentException unavailable(String code, String message) {
        return new FulfillmentException(HttpStatus.SERVICE_UNAVAILABLE, code, message);
    }
}
