package com.shangcheng.mall.order.web;

public record OrderItemResponse(
        long skuId,
        String productName,
        String skuName,
        long unitPrice,
        int quantity,
        long lineAmount,
        long cartVersion) {
}
