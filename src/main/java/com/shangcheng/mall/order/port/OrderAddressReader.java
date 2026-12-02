package com.shangcheng.mall.order.port;

import java.util.Optional;

public interface OrderAddressReader {

    Optional<OrderAddressSnapshot> findOwnedAddress(long userId, long addressId);
}
