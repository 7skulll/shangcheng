package com.shangcheng.mall.reconciliation.domain;

public enum DiscrepancyType {
    LOCAL_MISSING,
    CHANNEL_MISSING,
    STATUS_LAG,
    AMOUNT_MISMATCH,
    DUPLICATE_BILL_RECORD,
    UNMATCHED_AMBIGUOUS
}
