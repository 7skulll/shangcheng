package com.shangcheng.mall.order.port;

public interface OrderOutboxPort {

    void saveOrderExpiryRequested(OrderExpiryOutboxCommand command);

    default void saveOrderPaid(OrderPaidOutboxCommand command) {
    }

    default void saveOrderCompleted(OrderCompletedOutboxCommand command) {
    }

    default void saveOrderRefunded(OrderRefundedOutboxCommand command) {
    }
}
