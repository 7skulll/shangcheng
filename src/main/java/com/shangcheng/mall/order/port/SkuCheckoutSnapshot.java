package com.shangcheng.mall.order.port;

public record SkuCheckoutSnapshot(
        long skuId,
        String productName,
        String skuName,
        boolean sellable,
        long unitPriceFen) {
}
