package com.shangcheng.mall.order.api;

public enum OrderCloseOutcome {
    CLOSED,
    ALREADY_CLOSED,
    ALREADY_PAID,
    PENDING_VERIFICATION,
    NOT_EXPIRED,
    NOT_FOUND
}
