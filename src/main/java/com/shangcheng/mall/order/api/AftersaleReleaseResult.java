package com.shangcheng.mall.order.api;

public record AftersaleReleaseResult(
        String orderNo,
        String aftersaleNo,
        AftersaleReleaseOutcome outcome) {
}
