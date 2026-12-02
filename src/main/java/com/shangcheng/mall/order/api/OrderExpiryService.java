package com.shangcheng.mall.order.api;

import java.time.Instant;
import java.util.List;

public interface OrderExpiryService {

    OrderCloseResult closeExpiredOrder(String orderNo);

    List<ExpiredOrderCursor> findExpiredPendingOrders(Instant asOf,
                                                      Instant afterExpireAt,
                                                      String afterOrderNo,
                                                      int limit);
}
