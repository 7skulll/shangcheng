package com.shangcheng.mall.messaging.api;

import java.time.Instant;

public record ExpiredOrderSummary(String orderNo, Instant expireAt) {
}
