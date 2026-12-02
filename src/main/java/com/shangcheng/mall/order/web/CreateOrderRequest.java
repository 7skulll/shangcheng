package com.shangcheng.mall.order.web;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

public record CreateOrderRequest(
        @NotEmpty @Valid List<Item> items,
        @Min(1) Long couponId,
        @Min(1) Long addressId) {

    public CreateOrderRequest(List<Item> items) {
        this(items, null, null);
    }

    public record Item(
            @NotNull @Min(1) Long skuId,
            @NotNull @Min(1) Integer quantity,
            @NotNull @Min(0) Long cartVersion) {
    }
}
