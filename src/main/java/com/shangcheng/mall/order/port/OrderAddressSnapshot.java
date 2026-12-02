package com.shangcheng.mall.order.port;

public record OrderAddressSnapshot(
        long addressId,
        String receiverName,
        String receiverPhone,
        String receiverAddress) {
}
