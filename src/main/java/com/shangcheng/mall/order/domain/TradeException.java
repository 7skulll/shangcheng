package com.shangcheng.mall.order.domain;

import org.springframework.http.HttpStatus;

public class TradeException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public TradeException(HttpStatus status, String code, String message) {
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

    public static TradeException badRequest(String code, String message) {
        return new TradeException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static TradeException forbidden(String code, String message) {
        return new TradeException(HttpStatus.FORBIDDEN, code, message);
    }

    public static TradeException notFound(String code, String message) {
        return new TradeException(HttpStatus.NOT_FOUND, code, message);
    }

    public static TradeException conflict(String code, String message) {
        return new TradeException(HttpStatus.CONFLICT, code, message);
    }
}
