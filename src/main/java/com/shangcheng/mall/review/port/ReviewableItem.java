package com.shangcheng.mall.review.port;

public record ReviewableItem(long orderItemId, long skuId, String productName, String skuName) {
}
