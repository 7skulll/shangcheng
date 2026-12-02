package com.shangcheng.mall.address.api;

/**
 * 交易模块下单时读取的收货人快照。由地址簿按认证用户与地址 ID 提供，只返回本人地址。
 */
public record AddressContact(
        long addressId,
        String receiverName,
        String receiverPhone,
        String receiverAddress) {
}
