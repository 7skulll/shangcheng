package com.shangcheng.mall.messaging.api;

import java.time.Instant;
import java.util.List;

public interface OrderExpiryGateway {

    OrderCloseActionResult closeExpiredOrder(String orderNo, Instant now);

    List<ExpiredOrderSummary> findExpiredPendingOrders(Instant now,
                                                       Instant afterExpireAt,
                                                       String afterOrderNo,
                                                       int limit);
}
