package com.shangcheng.mall.address.web;

import com.shangcheng.mall.address.domain.AddressException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages = "com.shangcheng.mall.address")
public class AddressExceptionHandler {

    @ExceptionHandler(AddressException.class)
    public ResponseEntity<ErrorBody> handleAddressException(AddressException ex) {
        return ResponseEntity.status(ex.getStatus()).body(new ErrorBody(ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorBody> handleValidation(MethodArgumentNotValidException ex) {
        return ResponseEntity.badRequest().body(new ErrorBody("VALIDATION_FAILED", ex.getMessage()));
    }

    public record ErrorBody(String code, String message) {
    }
}
