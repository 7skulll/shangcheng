package com.shangcheng.mall.user.web;

import java.util.Map;

import com.shangcheng.mall.user.domain.UserAuthException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class UserAuthExceptionHandler {

    @ExceptionHandler(UserAuthException.class)
    public ResponseEntity<Map<String, String>> handleUserAuthException(UserAuthException ex) {
        return ResponseEntity.status(ex.getStatus())
                .body(Map.of("code", ex.getCode(), "message", ex.getMessage()));
    }
}
