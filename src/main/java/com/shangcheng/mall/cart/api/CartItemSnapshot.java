package com.shangcheng.mall.cart.api;

public record CartItemSnapshot(
        long skuId,
        int quantity,
        long version,
        boolean selected) {
}
