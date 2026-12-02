package com.shangcheng.mall.order.api;

import com.shangcheng.mall.order.domain.OrderStatus;

public record OrderCloseResult(String orderNo, OrderCloseOutcome outcome, OrderStatus currentStatus) {
}
