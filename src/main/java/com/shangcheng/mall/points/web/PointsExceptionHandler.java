package com.shangcheng.mall.points.web;

import java.util.Map;

import com.shangcheng.mall.points.domain.PointsException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class PointsExceptionHandler {

    @ExceptionHandler(PointsException.class)
    public ResponseEntity<Map<String, Object>> handlePointsException(PointsException ex) {
        return ResponseEntity.status(ex.getStatus())
                .body(Map.of(
                        "code", ex.getCode(),
                        "message", ex.getMessage()));
    }
}
