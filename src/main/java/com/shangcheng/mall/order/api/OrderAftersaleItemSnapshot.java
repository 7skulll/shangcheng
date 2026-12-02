package com.shangcheng.mall.order.api;

public record OrderAftersaleItemSnapshot(
        long orderItemId,
        long skuId,
        String productName,
        String skuName,
        long unitPrice,
        int quantity,
        long lineAmount) {
}
