package com.shangcheng.mall.reconciliation.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.reconciliation.bill.ChannelBillParser;
import com.shangcheng.mall.reconciliation.bill.ChannelBillReaderPort;
import com.shangcheng.mall.reconciliation.bill.ChannelBillReaderRegistry;
import com.shangcheng.mall.reconciliation.bill.ChannelBillRecord;
import com.shangcheng.mall.reconciliation.domain.DiscrepancyStatus;
import com.shangcheng.mall.reconciliation.domain.DiscrepancyType;
import com.shangcheng.mall.reconciliation.domain.ReconciliationBatchEntity;
import com.shangcheng.mall.reconciliation.domain.ReconciliationBatchStatus;
import com.shangcheng.mall.reconciliation.domain.ReconciliationBizType;
import com.shangcheng.mall.reconciliation.domain.ReconciliationDiscrepancyActionEntity;
import com.shangcheng.mall.reconciliation.domain.ReconciliationDiscrepancyEntity;
import com.shangcheng.mall.reconciliation.mapper.ReconciliationBatchMapper;
import com.shangcheng.mall.reconciliation.mapper.ReconciliationDiscrepancyActionMapper;
import com.shangcheng.mall.reconciliation.mapper.ReconciliationDiscrepancyMapper;
import com.shangcheng.mall.reconciliation.web.ReconciliationDtos;
import org.springframework.stereotype.Service;

/**
 * Non-transactional reconciliation facade.
 * Bill parsing and external ChannelBillReaderPort calls run outside DB transactions;
 * persistence and trade compensations delegate to ReconciliationTxService.
 */
@Service
public class ReconciliationService {

    public static final int DEFAULT_GRACE_MINUTES = 30;

    private final ReconciliationTxService txService;
    private final ReconciliationAuditTxService auditTxService;
    private final ChannelBillParser billParser;
    private final ChannelBillReaderRegistry billReaderRegistry;
    private final ReconciliationBatchMapper batchMapper;
    private final ReconciliationDiscrepancyMapper discrepancyMapper;
    private final ReconciliationDiscrepancyActionMapper actionMapper;

    public ReconciliationService(ReconciliationTxService txService,
                                 ReconciliationAuditTxService auditTxService,
                                 ChannelBillParser billParser,
                                 ChannelBillReaderRegistry billReaderRegistry,
                                 ReconciliationBatchMapper batchMapper,
                                 ReconciliationDiscrepancyMapper discrepancyMapper,
                                 ReconciliationDiscrepancyActionMapper actionMapper) {
        this.txService = txService;
        this.auditTxService = auditTxService;
        this.billParser = billParser;
        this.billReaderRegistry = billReaderRegistry;
        this.batchMapper = batchMapper;
        this.discrepancyMapper = discrepancyMapper;
        this.actionMapper = actionMapper;
    }

    public ReconciliationDtos.BatchResponse importAndReconcile(long operatorId,
                                                               ReconciliationDtos.ImportBillRequest request) {
        boolean hasRecords = request.records() != null;
        boolean hasCsv = request.csvContent() != null && !request.csvContent().isBlank();
        if (hasRecords && hasCsv) {
            throw TradeException.badRequest("INVALID_BILL_INPUT",
                    "Provide either records or csvContent, not both");
        }

        List<ChannelBillRecord> billRecords;
        if (hasCsv) {
            billRecords = billParser.parseCsv(request.csvContent());
        } else if (hasRecords) {
            billRecords = request.records().stream()
                    .map(r -> new ChannelBillRecord(
                            r.bizType(),
                            blankToNull(r.localBizNo()),
                            blankToNull(r.channelTradeNo()),
                            blankToNull(r.orderNo()),
                            r.amount(),
                            r.currency().trim().toUpperCase(),
                            r.channelStatus().trim().toUpperCase(),
                            r.occurredAt()))
                    .toList();
        } else {
            billRecords = List.of();
        }

        int graceMinutes = request.graceMinutes() == null ? DEFAULT_GRACE_MINUTES : request.graceMinutes();
        ReconciliationBatchEntity batch = txService.executeReconciliation(
                request.channel().trim(),
                request.merchantId().trim(),
                request.billDate(),
                request.currency().trim().toUpperCase(),
                graceMinutes,
                billRecords,
                operatorId);
        return toBatchResponse(batch);
    }

    public ReconciliationDtos.BatchResponse fetchAndReconcile(long operatorId,
                                                              ReconciliationDtos.FetchBillRequest request) {
        String channel = request.channel().trim();
        String merchantId = request.merchantId().trim();
        String currency = request.currency().trim().toUpperCase();
        int graceMinutes = request.graceMinutes() == null ? DEFAULT_GRACE_MINUTES : request.graceMinutes();

        // External bill download strictly outside DB transaction.
        ChannelBillReaderPort reader = billReaderRegistry.getRequired(channel);
        List<ChannelBillRecord> billRecords = reader.fetchBill(merchantId, request.billDate(), currency);

        ReconciliationBatchEntity batch = txService.executeReconciliation(
                channel, merchantId, request.billDate(), currency, graceMinutes, billRecords, operatorId);
        return toBatchResponse(batch);
    }

    public List<ReconciliationDtos.BatchResponse> listBatches(String channel,
                                                              String merchantId,
                                                              LocalDate billDate,
                                                              int offset,
                                                              int limit) {
        int safeOffset = Math.max(0, offset);
        int safeLimit = Math.min(Math.max(1, limit), 100);
        return batchMapper.listBatches(channel, merchantId, billDate, safeOffset, safeLimit)
                .stream()
                .map(ReconciliationService::toBatchResponse)
                .toList();
    }

    public ReconciliationDtos.BatchResponse getBatch(String batchNo) {
        ReconciliationBatchEntity batch = batchMapper.findByBatchNo(batchNo);
        if (batch == null) {
            throw TradeException.notFound("RECONCILIATION_BATCH_NOT_FOUND",
                    "Reconciliation batch not found: " + batchNo);
        }
        return toBatchResponse(batch);
    }

    public List<ReconciliationDtos.DiscrepancyResponse> listDiscrepancies(String batchNo,
                                                                          String channel,
                                                                          String merchantId,
                                                                          LocalDate billDate,
                                                                          String bizType,
                                                                          String discrepancyType,
                                                                          String status,
                                                                          int offset,
                                                                          int limit) {
        int safeOffset = Math.max(0, offset);
        int safeLimit = Math.min(Math.max(1, limit), 100);
        return discrepancyMapper.listDiscrepancies(
                        batchNo, channel, merchantId, billDate, bizType, discrepancyType, status,
                        safeOffset, safeLimit)
                .stream()
                .map(ReconciliationService::toDiscrepancyResponse)
                .toList();
    }

    public ReconciliationDtos.DiscrepancyDetailResponse getDiscrepancyDetail(String discrepancyNo) {
        ReconciliationDiscrepancyEntity d = discrepancyMapper.findByDiscrepancyNo(discrepancyNo);
        if (d == null) {
            throw TradeException.notFound("DISCREPANCY_NOT_FOUND",
                    "Reconciliation discrepancy not found: " + discrepancyNo);
        }
        List<ReconciliationDtos.DiscrepancyActionResponse> actions = actionMapper.findByDiscrepancyId(d.getId())
                .stream()
                .map(ReconciliationService::toActionResponse)
                .toList();
        return new ReconciliationDtos.DiscrepancyDetailResponse(toDiscrepancyResponse(d), actions);
    }

    public ReconciliationDtos.DiscrepancyDetailResponse resolveDiscrepancy(long operatorId,
                                                                           String discrepancyNo,
                                                                           ReconciliationDtos.ResolveDiscrepancyRequest request) {
        ReconciliationDiscrepancyEntity resolved;
        try {
            resolved = txService.resolveDiscrepancy(
                    discrepancyNo, request.action(), request.note(), operatorId);
        } catch (TradeException ex) {
            if ("RECONCILIATION_AUTO_COMPENSATE_FORBIDDEN".equals(ex.getCode())
                    || "RECONCILIATION_PAID_AFTER_CLOSED".equals(ex.getCode())) {
                ReconciliationDiscrepancyEntity existing = discrepancyMapper.findByDiscrepancyNo(discrepancyNo);
                if (existing != null) {
                    auditTxService.recordRejectedAction(
                            existing.getId(),
                            discrepancyNo,
                            request.action().name(),
                            operatorId,
                            existing.getStatus(),
                            ex.getMessage());
                }
            }
            throw ex;
        }
        List<ReconciliationDtos.DiscrepancyActionResponse> actions = actionMapper.findByDiscrepancyId(resolved.getId())
                .stream()
                .map(ReconciliationService::toActionResponse)
                .toList();
        return new ReconciliationDtos.DiscrepancyDetailResponse(toDiscrepancyResponse(resolved), actions);
    }

    private static ReconciliationDtos.BatchResponse toBatchResponse(ReconciliationBatchEntity b) {
        return new ReconciliationDtos.BatchResponse(
                b.getBatchNo(),
                b.getChannel(),
                b.getMerchantId(),
                b.getBillDate(),
                b.getCurrency(),
                ReconciliationBatchStatus.valueOf(b.getStatus()),
                b.getWindowGraceMinutes(),
                b.getBillDigest(),
                b.getTotalBillRecords(),
                b.getTotalLocalRecords(),
                b.getMatchedCount(),
                b.getDiscrepancyCount(),
                b.getRunCount(),
                b.getLastOperatorId(),
                toInstant(b.getStartedAt()),
                toInstant(b.getCompletedAt()));
    }

    private static ReconciliationDtos.DiscrepancyResponse toDiscrepancyResponse(ReconciliationDiscrepancyEntity d) {
        return new ReconciliationDtos.DiscrepancyResponse(
                d.getDiscrepancyNo(),
                d.getChannel(),
                d.getMerchantId(),
                d.getBillDate(),
                d.getCurrency(),
                ReconciliationBizType.valueOf(d.getBizType()),
                DiscrepancyType.valueOf(d.getDiscrepancyType()),
                d.getLocalBizNo(),
                d.getOrderNo(),
                d.getChannelTradeNo(),
                d.getLocalAmount(),
                d.getChannelAmount(),
                d.getLocalStatus(),
                d.getChannelStatus(),
                toInstant(d.getChannelOccurredAt()),
                d.getDetail(),
                DiscrepancyStatus.valueOf(d.getStatus()),
                d.getResolutionAction(),
                d.getResolutionNote(),
                d.getResolvedBy(),
                toInstant(d.getResolvedAt()));
    }

    private static ReconciliationDtos.DiscrepancyActionResponse toActionResponse(
            ReconciliationDiscrepancyActionEntity a) {
        return new ReconciliationDtos.DiscrepancyActionResponse(
                a.getId(),
                a.getDiscrepancyNo(),
                a.getActionType(),
                a.getOperatorId(),
                a.getBeforeStatus(),
                a.getAfterStatus(),
                a.getOutcome(),
                a.getNote(),
                toInstant(a.getCreatedAt()));
    }

    private static Instant toInstant(LocalDateTime dt) {
        return dt == null ? null : dt.toInstant(ZoneOffset.UTC);
    }

    private static String blankToNull(String s) {
        if (s == null) {
            return null;
        }
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
