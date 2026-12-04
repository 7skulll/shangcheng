package com.shangcheng.mall.order.web;

public record OrderItemResponse(
        Long orderItemId,
        long skuId,
        String productName,
        String skuName,
        long unitPrice,
        int quantity,
        long lineAmount,
        long cartVersion) {
}
