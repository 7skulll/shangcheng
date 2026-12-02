package com.shangcheng.mall.inventory.api;

public record SkuQuantity(long skuId, int quantity) {

    public SkuQuantity {
        if (skuId <= 0) {
            throw new IllegalArgumentException("skuId must be positive");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
    }
}
