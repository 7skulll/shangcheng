package com.shangcheng.mall.aftersale.domain;

public enum AftersaleStatus {
    REQUESTED,
    REJECTED,
    RETURN_PENDING,
    REFUND_PENDING,
    REFUNDED;

    public boolean isActive() {
        return this == REQUESTED || this == RETURN_PENDING || this == REFUND_PENDING;
    }

    public boolean isTerminal() {
        return this == REJECTED || this == REFUNDED;
    }
}
