package com.shangcheng.mall.messaging.api;

public enum OrderCloseActionResult {
    CLOSED,
    ALREADY_CLOSED,
    ALREADY_PAID,
    NOT_EXPIRED,
    NOT_FOUND
}
