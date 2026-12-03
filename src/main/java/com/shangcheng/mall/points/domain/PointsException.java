package com.shangcheng.mall.points.domain;

import org.springframework.http.HttpStatus;

public class PointsException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public PointsException(HttpStatus status, String code, String message) {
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

    public static PointsException forbidden(String code, String message) {
        return new PointsException(HttpStatus.FORBIDDEN, code, message);
    }
}
