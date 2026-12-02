package com.shangcheng.mall.address.api;

import java.util.Optional;

/**
 * 供交易模块读取地址快照的应用接口。SC-007 将把它适配到 {@code OrderAddressReader}。
 */
public interface AddressQueryService {

    Optional<AddressContact> findOwnedAddress(long userId, long addressId);
}
