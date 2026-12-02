package com.shangcheng.mall.order.port;

public interface OrderOutboxPort {

    void saveOrderExpiryRequested(OrderExpiryOutboxCommand command);
}
