package com.shangcheng.mall.reconciliation.bill;

import java.time.Instant;

import com.shangcheng.mall.reconciliation.domain.ReconciliationBizType;

/**
 * Normalized channel bill row for payment or refund reconciliation.
 * Deliberately excludes sensitive credentials, card numbers, or raw callback payloads.
 */
public record ChannelBillRecord(
        ReconciliationBizType bizType,
        String localBizNo,
        String channelTradeNo,
        String orderNo,
        long amount,
        String currency,
        String channelStatus,
        Instant occurredAt) {
}
