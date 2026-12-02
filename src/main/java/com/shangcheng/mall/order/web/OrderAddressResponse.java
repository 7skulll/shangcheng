package com.shangcheng.mall.order.web;

public record OrderAddressResponse(
        Long addressId,
        String receiverName,
        String receiverPhone,
        String receiverAddress) {
}
