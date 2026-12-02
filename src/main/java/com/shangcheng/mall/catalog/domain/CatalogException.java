package com.shangcheng.mall.catalog.domain;

import org.springframework.http.HttpStatus;

public class CatalogException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public CatalogException(HttpStatus status, String code, String message) {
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

    public static CatalogException notFound(String message) {
        return new CatalogException(HttpStatus.NOT_FOUND, "CATALOG_NOT_FOUND", message);
    }

    public static CatalogException badRequest(String message) {
        return new CatalogException(HttpStatus.BAD_REQUEST, "CATALOG_BAD_REQUEST", message);
    }

    public static CatalogException conflict(String message) {
        return new CatalogException(HttpStatus.CONFLICT, "CATALOG_CONFLICT", message);
    }
}
