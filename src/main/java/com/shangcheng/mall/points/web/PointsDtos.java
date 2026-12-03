package com.shangcheng.mall.points.web;

import java.time.Instant;

public final class PointsDtos {

    private PointsDtos() {
    }

    public record PointsAccountResponse(
            long userId,
            long balance,
            long totalEarned,
            long totalDeducted,
            Instant updatedAt) {
    }

    public record PointsLedgerItemResponse(
            long id,
            long userId,
            String orderNo,
            String eventId,
            String changeType,
            long pointsDelta,
            long balanceAfter,
            String remark,
            Instant createdAt) {
    }
}
