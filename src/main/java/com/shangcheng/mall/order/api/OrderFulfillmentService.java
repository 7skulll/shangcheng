package com.shangcheng.mall.order.api;

import java.util.Optional;

public interface OrderFulfillmentService {

    OrderFulfillmentResult markOrderShipped(String orderNo);

    OrderFulfillmentResult confirmOrderReceived(long userId, String orderNo);

    Optional<Long> findOrderOwnerId(String orderNo);
}
