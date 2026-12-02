package com.shangcheng.mall.address.domain;

import org.springframework.http.HttpStatus;

public class AddressException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public AddressException(HttpStatus status, String code, String message) {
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

    public static AddressException notFound(long addressId) {
        return new AddressException(HttpStatus.NOT_FOUND, "ADDRESS_NOT_FOUND",
                "Address not found: " + addressId);
    }

    public static AddressException badRequest(String code, String message) {
        return new AddressException(HttpStatus.BAD_REQUEST, code, message);
    }
}
