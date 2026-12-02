package com.shangcheng.mall.cart.web;

import java.util.List;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public final class CartDtos {

    private CartDtos() {
    }

    public record AddCartItemRequest(
            @NotNull Long skuId,
            @NotNull @Min(1) Integer quantity) {
    }

    public record UpdateCartItemRequest(
            @NotNull @Min(0) Integer quantity,
            Boolean selected) {
    }

    public record CartItemView(
            long skuId,
            int quantity,
            long version,
            boolean selected,
            String productName,
            String skuName,
            Long displayPriceFen,
            boolean sellable) {
    }

    public record CartView(
            long userId,
            List<CartItemView> items) {
    }
}
