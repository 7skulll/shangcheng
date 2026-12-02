package com.shangcheng.mall.order.api;

public interface OrderFulfillmentService {

    OrderFulfillmentResult markOrderShipped(String orderNo);

    OrderFulfillmentResult confirmOrderReceived(long userId, String orderNo);
}
