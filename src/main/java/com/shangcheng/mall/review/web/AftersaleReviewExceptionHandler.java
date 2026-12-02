package com.shangcheng.mall.review.web;

import com.shangcheng.mall.aftersale.domain.AftersaleException;
import com.shangcheng.mall.review.domain.ReviewException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages = {"com.shangcheng.mall.aftersale", "com.shangcheng.mall.review"})
public class AftersaleReviewExceptionHandler {

    @ExceptionHandler(AftersaleException.class)
    public ResponseEntity<ErrorBody> handleAftersale(AftersaleException ex) {
        return ResponseEntity.status(ex.getStatus()).body(new ErrorBody(ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(ReviewException.class)
    public ResponseEntity<ErrorBody> handleReview(ReviewException ex) {
        return ResponseEntity.status(ex.getStatus()).body(new ErrorBody(ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorBody> handleValidation(MethodArgumentNotValidException ex) {
        return ResponseEntity.badRequest().body(new ErrorBody("VALIDATION_FAILED", ex.getMessage()));
    }

    public record ErrorBody(String code, String message) {
    }
}
