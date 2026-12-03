package com.shangcheng.mall.order.web;

import com.shangcheng.mall.inventory.domain.InsufficientInventoryException;
import com.shangcheng.mall.inventory.domain.InventoryStateException;
import com.shangcheng.mall.order.domain.TradeException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages = {
        "com.shangcheng.mall.inventory",
        "com.shangcheng.mall.order",
        "com.shangcheng.mall.payment",
        "com.shangcheng.mall.reconciliation"
})
public class TradeExceptionHandler {

    @ExceptionHandler(TradeException.class)
    public ResponseEntity<ErrorBody> handleTradeException(TradeException ex) {
        return ResponseEntity.status(ex.getStatus()).body(new ErrorBody(ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(InsufficientInventoryException.class)
    public ResponseEntity<ErrorBody> handleInsufficientInventory(InsufficientInventoryException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorBody("INSUFFICIENT_INVENTORY", ex.getMessage()));
    }

    @ExceptionHandler(InventoryStateException.class)
    public ResponseEntity<ErrorBody> handleInventoryState(InventoryStateException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorBody("INVENTORY_STATE_CONFLICT", ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorBody> handleIllegalArgument(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorBody("BAD_REQUEST", ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorBody> handleValidation(MethodArgumentNotValidException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorBody("VALIDATION_FAILED", ex.getMessage()));
    }

    public record ErrorBody(String code, String message) {
    }
}
