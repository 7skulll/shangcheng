package com.shangcheng.mall.aftersale.port;

public record AftersaleHold(
        String orderNo,
        String aftersaleNo,
        String orderStatus,
        long refundableAmount,
        String currency,
        String paymentNo,
        boolean alreadyReserved) {
}
