package com.shangcheng.mall.aftersale.web;

import java.time.Instant;

import com.shangcheng.mall.aftersale.domain.AftersaleType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class AftersaleDtos {

    private AftersaleDtos() {
    }

    public record CreateAftersaleRequest(
            @NotBlank @Size(max = 64) String orderNo,
            @NotNull AftersaleType type,
            @Size(max = 512) String reason) {
    }

    public record ReviewRequest(@Size(max = 512) String note) {
    }

    public record ReturnShipmentRequest(
            @NotBlank @Size(max = 64) String carrier,
            @NotBlank @Size(max = 64) String trackingNo) {
    }

    public record MockRefundRequest(Boolean simulateFailure, @Size(max = 512) String failureReason) {
    }

    public record ReturnShipmentView(String carrier, String trackingNo, Instant submittedAt) {
    }

    public record AftersaleResponse(
            String aftersaleNo,
            String orderNo,
            AftersaleType type,
            String status,
            String reason,
            long refundAmount,
            String currency,
            String refundNo,
            String refundFailureReason,
            String reviewNote,
            Instant reviewedAt,
            Instant refundedAt,
            Instant createdAt,
            Instant updatedAt,
            ReturnShipmentView returnShipment,
            Instant acceptedAt) {
    }
}
