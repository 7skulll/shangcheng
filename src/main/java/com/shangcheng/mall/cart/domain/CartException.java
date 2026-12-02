package com.shangcheng.mall.cart.domain;

import org.springframework.http.HttpStatus;

public class CartException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public CartException(HttpStatus status, String code, String message) {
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

    public static CartException badRequest(String message) {
        return new CartException(HttpStatus.BAD_REQUEST, "CART_BAD_REQUEST", message);
    }

    public static CartException notFound(String message) {
        return new CartException(HttpStatus.NOT_FOUND, "CART_NOT_FOUND", message);
    }
}
