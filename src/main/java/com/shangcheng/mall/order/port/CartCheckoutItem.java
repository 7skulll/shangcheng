package com.shangcheng.mall.order.port;

public record CartCheckoutItem(long skuId, int quantity, long cartVersion) {
}
