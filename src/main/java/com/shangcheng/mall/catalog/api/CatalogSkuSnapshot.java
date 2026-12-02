package com.shangcheng.mall.catalog.api;

public record CatalogSkuSnapshot(
        long skuId,
        String productName,
        String skuName,
        boolean sellable,
        long unitPriceFen) {
}
