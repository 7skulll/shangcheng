package com.shangcheng.mall.cart.web;

import com.shangcheng.mall.cart.api.CartItemSnapshot;
import com.shangcheng.mall.cart.service.RedisCartService;
import com.shangcheng.mall.user.api.AuthContext;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cart")
public class CartController {

    private final RedisCartService cartService;
    private final AuthContext authContext;

    public CartController(RedisCartService cartService, AuthContext authContext) {
        this.cartService = cartService;
        this.authContext = authContext;
    }

    @GetMapping
    public CartDtos.CartView getCart() {
        long userId = authContext.requireCurrentUserId();
        return cartService.getCartView(userId);
    }

    @PostMapping("/items")
    @ResponseStatus(HttpStatus.CREATED)
    public CartItemSnapshot addItem(@Valid @RequestBody CartDtos.AddCartItemRequest request) {
        long userId = authContext.requireCurrentUserId();
        return cartService.addItem(userId, request.skuId(), request.quantity());
    }

    @PutMapping("/items/{skuId}")
    public ResponseEntity<CartItemSnapshot> updateItem(@PathVariable long skuId,
                                                       @Valid @RequestBody CartDtos.UpdateCartItemRequest request) {
        long userId = authContext.requireCurrentUserId();
        CartItemSnapshot updated = cartService.updateItem(userId, skuId, request.quantity(), request.selected());
        if (updated == null) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(updated);
    }

    @DeleteMapping("/items/{skuId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeItem(@PathVariable long skuId) {
        long userId = authContext.requireCurrentUserId();
        cartService.removeItem(userId, skuId);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearCart() {
        long userId = authContext.requireCurrentUserId();
        cartService.clearCart(userId);
    }
}
