package com.shangcheng.mall.order.api;

import java.time.Instant;

public record ExpiredOrderCursor(String orderNo, Instant expireAt) {
}
