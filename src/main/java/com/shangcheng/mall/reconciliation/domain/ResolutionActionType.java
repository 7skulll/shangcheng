package com.shangcheng.mall.reconciliation.domain;

public enum ResolutionActionType {
    COMPENSATE_PAYMENT,
    COMPENSATE_REFUND,
    MANUAL_RESOLVE,
    MARK_IGNORED,
    AUTO_CLEARED_ON_RERUN
}
