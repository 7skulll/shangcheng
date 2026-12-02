package com.shangcheng.mall.aftersale.port;

public record AftersaleItemView(
        long orderItemId,
        long skuId,
        String productName,
        String skuName,
        long unitPrice,
        int quantity,
        long lineAmount) {
}
