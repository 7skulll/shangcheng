package com.shangcheng.mall.order.api;

import com.shangcheng.mall.order.domain.AftersaleType;

public interface OrderAftersaleTradeService {

    OrderAftersaleSnapshot getOrderSnapshotForAftersale(long userId, String orderNo);

    AftersaleHoldResult reserveAftersale(long userId, String orderNo, String aftersaleNo, AftersaleType type);

    AftersaleReleaseResult releaseAftersale(String orderNo, String aftersaleNo);

    AftersaleRestockResult restockForReturnAcceptance(String orderNo, String aftersaleNo);

    RefundExecutionResult executeMockRefund(String orderNo, String aftersaleNo);

    RefundExecutionResult executeMockRefund(String orderNo, String aftersaleNo, boolean simulateFailure, String failureReason);
}
