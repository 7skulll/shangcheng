package com.shangcheng.mall.aftersale.port;

import java.time.Instant;

/**
 * 模拟退款执行结果。{@code succeeded} 为 false 时表示渠道失败，工单保留待退款状态并可复用同一退款单号重试。
 */
public record RefundOutcome(
        String refundNo,
        long amount,
        String currency,
        String recordStatus,
        boolean succeeded,
        boolean restocked,
        String failureReason,
        Instant refundedAt) {
}
