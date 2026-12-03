package com.shangcheng.mall.reconciliation.web;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.shangcheng.mall.reconciliation.domain.DiscrepancyStatus;
import com.shangcheng.mall.reconciliation.domain.DiscrepancyType;
import com.shangcheng.mall.reconciliation.domain.ReconciliationBatchStatus;
import com.shangcheng.mall.reconciliation.domain.ReconciliationBizType;
import com.shangcheng.mall.reconciliation.domain.ResolutionActionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public final class ReconciliationDtos {

    private ReconciliationDtos() {
    }

    public record BillItemRequest(
            @NotNull ReconciliationBizType bizType,
            String localBizNo,
            String channelTradeNo,
            String orderNo,
            @Min(0) long amount,
            @NotBlank String currency,
            @NotBlank String channelStatus,
            @NotNull Instant occurredAt) {
    }

    public record ImportBillRequest(
            @NotBlank String channel,
            @NotBlank String merchantId,
            @NotNull LocalDate billDate,
            @NotBlank String currency,
            @Min(0) @Max(720) Integer graceMinutes,
            @Valid List<BillItemRequest> records,
            String csvContent) {
    }

    public record FetchBillRequest(
            @NotBlank String channel,
            @NotBlank String merchantId,
            @NotNull LocalDate billDate,
            @NotBlank String currency,
            @Min(0) @Max(720) Integer graceMinutes) {
    }

    public record ResolveDiscrepancyRequest(
            @NotNull ResolutionActionType action,
            String note) {
    }

    public record BatchResponse(
            String batchNo,
            String channel,
            String merchantId,
            LocalDate billDate,
            String currency,
            ReconciliationBatchStatus status,
            int windowGraceMinutes,
            String billDigest,
            int totalBillRecords,
            int totalLocalRecords,
            int matchedCount,
            int discrepancyCount,
            int runCount,
            Long lastOperatorId,
            Instant startedAt,
            Instant completedAt) {
    }

    public record DiscrepancyResponse(
            String discrepancyNo,
            String channel,
            String merchantId,
            LocalDate billDate,
            String currency,
            ReconciliationBizType bizType,
            DiscrepancyType discrepancyType,
            String localBizNo,
            String orderNo,
            String channelTradeNo,
            Long localAmount,
            Long channelAmount,
            String localStatus,
            String channelStatus,
            Instant channelOccurredAt,
            String detail,
            DiscrepancyStatus status,
            String resolutionAction,
            String resolutionNote,
            Long resolvedBy,
            Instant resolvedAt) {
    }

    public record DiscrepancyActionResponse(
            long id,
            String discrepancyNo,
            String actionType,
            long operatorId,
            String beforeStatus,
            String afterStatus,
            String outcome,
            String note,
            Instant createdAt) {
    }

    public record DiscrepancyDetailResponse(
            DiscrepancyResponse discrepancy,
            List<DiscrepancyActionResponse> actions) {
    }
}
