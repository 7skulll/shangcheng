package com.shangcheng.mall.messaging.api;

public enum OrderCloseActionResult {
    CLOSED,
    ALREADY_CLOSED,
    ALREADY_PAID,
    PENDING_VERIFICATION,
    NOT_EXPIRED,
    NOT_FOUND
}
