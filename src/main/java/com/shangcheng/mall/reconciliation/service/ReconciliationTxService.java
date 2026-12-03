package com.shangcheng.mall.reconciliation.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.payment.domain.PaymentRecordEntity;
import com.shangcheng.mall.payment.domain.PaymentStatus;
import com.shangcheng.mall.payment.domain.RefundRecordEntity;
import com.shangcheng.mall.payment.domain.RefundRecordStatus;
import com.shangcheng.mall.payment.mapper.PaymentRecordMapper;
import com.shangcheng.mall.payment.mapper.RefundRecordMapper;
import com.shangcheng.mall.payment.service.PaymentTxService;
import com.shangcheng.mall.reconciliation.bill.ChannelBillRecord;
import com.shangcheng.mall.reconciliation.domain.DiscrepancyStatus;
import com.shangcheng.mall.reconciliation.domain.DiscrepancyType;
import com.shangcheng.mall.reconciliation.domain.ReconciliationBatchEntity;
import com.shangcheng.mall.reconciliation.domain.ReconciliationBatchStatus;
import com.shangcheng.mall.reconciliation.domain.ReconciliationBizType;
import com.shangcheng.mall.reconciliation.domain.ReconciliationDiscrepancyActionEntity;
import com.shangcheng.mall.reconciliation.domain.ReconciliationDiscrepancyEntity;
import com.shangcheng.mall.reconciliation.domain.ResolutionActionType;
import com.shangcheng.mall.reconciliation.mapper.ReconciliationBatchMapper;
import com.shangcheng.mall.reconciliation.mapper.ReconciliationDiscrepancyActionMapper;
import com.shangcheng.mall.reconciliation.mapper.ReconciliationDiscrepancyMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional reconciliation matching and discrepancy resolution engine.
 * All trade state compensations strictly delegate to PaymentTxService.
 */
@Service
public class ReconciliationTxService {

    private static final DateTimeFormatter NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS")
            .withZone(ZoneOffset.UTC);

    private final ReconciliationBatchMapper batchMapper;
    private final ReconciliationDiscrepancyMapper discrepancyMapper;
    private final ReconciliationDiscrepancyActionMapper actionMapper;
    private final PaymentRecordMapper paymentRecordMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final PaymentTxService paymentTxService;
    private final Clock clock;

    public ReconciliationTxService(ReconciliationBatchMapper batchMapper,
                                   ReconciliationDiscrepancyMapper discrepancyMapper,
                                   ReconciliationDiscrepancyActionMapper actionMapper,
                                   PaymentRecordMapper paymentRecordMapper,
                                   RefundRecordMapper refundRecordMapper,
                                   PaymentTxService paymentTxService,
                                   Clock clock) {
        this.batchMapper = batchMapper;
        this.discrepancyMapper = discrepancyMapper;
        this.actionMapper = actionMapper;
        this.paymentRecordMapper = paymentRecordMapper;
        this.refundRecordMapper = refundRecordMapper;
        this.paymentTxService = paymentTxService;
        this.clock = clock;
    }

    private record CandidateDiscrepancy(
            ReconciliationBizType bizType,
            DiscrepancyType discrepancyType,
            String dedupKey,
            String localBizNo,
            String orderNo,
            String channelTradeNo,
            Long localAmount,
            Long channelAmount,
            String localStatus,
            String channelStatus,
            LocalDateTime channelOccurredAt,
            String detail) {
    }

    @Transactional
    public ReconciliationBatchEntity executeReconciliation(String channel,
                                                           String merchantId,
                                                           LocalDate billDate,
                                                           String currency,
                                                           int graceMinutes,
                                                           List<ChannelBillRecord> billRecords,
                                                           long operatorId) {
        Instant now = now();
        LocalDateTime nowUtc = toUtc(now);
        String normalizedCurrency = currency.trim().toUpperCase();

        batchMapper.insertIgnore(
                generateNo("RCN", now),
                channel,
                merchantId,
                billDate,
                normalizedCurrency,
                ReconciliationBatchStatus.RUNNING.name(),
                graceMinutes,
                operatorId,
                nowUtc);

        ReconciliationBatchEntity batch = batchMapper.findByScopeForUpdate(
                channel, merchantId, billDate, normalizedCurrency);
        batch.setStatus(ReconciliationBatchStatus.RUNNING.name());
        batch.setWindowGraceMinutes(graceMinutes);
        batch.setLastOperatorId(operatorId);
        batch.setStartedAt(nowUtc);
        batch.setUpdatedAt(nowUtc);
        batchMapper.updateById(batch);

        List<ChannelBillRecord> paymentBills = new ArrayList<>();
        List<ChannelBillRecord> refundBills = new ArrayList<>();
        for (ChannelBillRecord rec : billRecords) {
            if (rec.bizType() == ReconciliationBizType.PAYMENT) {
                paymentBills.add(rec);
            } else {
                refundBills.add(rec);
            }
        }

        Map<String, CandidateDiscrepancy> candidates = new LinkedHashMap<>();
        Set<Long> matchedPaymentIds = new HashSet<>();
        Set<Long> matchedRefundIds = new HashSet<>();
        int matchedCount = 0;

        matchedCount += reconcilePaymentBills(channel, merchantId, normalizedCurrency,
                paymentBills, matchedPaymentIds, candidates);
        matchedCount += reconcileRefundBills(channel, merchantId, normalizedCurrency,
                refundBills, matchedRefundIds, candidates);

        LocalDateTime dayStart = billDate.atStartOfDay();
        LocalDateTime dayEnd = billDate.plusDays(1).atStartOfDay();
        LocalDateTime coreStart = dayStart.plusMinutes(graceMinutes);
        LocalDateTime coreEnd = dayEnd.minusMinutes(graceMinutes);

        List<PaymentRecordEntity> localPayments = paymentRecordMapper.findSucceededByScopeAndPaidAtRange(
                channel, merchantId, normalizedCurrency, dayStart, dayEnd);
        List<RefundRecordEntity> localRefunds = refundRecordMapper.findSucceededByScopeAndRefundedAtRange(
                channel, merchantId, normalizedCurrency, dayStart, dayEnd);

        for (PaymentRecordEntity p : localPayments) {
            if (matchedPaymentIds.contains(p.getId())) {
                continue;
            }
            if (isInsideCoreWindow(p.getPaidAt(), graceMinutes, coreStart, coreEnd)) {
                String dedupKey = "PAYMENT:" + p.getPaymentNo() + ":CHANNEL_MISSING";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.PAYMENT,
                        DiscrepancyType.CHANNEL_MISSING,
                        dedupKey,
                        p.getPaymentNo(),
                        p.getOrderNo(),
                        p.getChannelTradeNo(),
                        p.getAmount(),
                        null,
                        p.getStatus(),
                        null,
                        null,
                        "Local SUCCEEDED payment missing from channel bill for " + billDate));
            }
        }

        for (RefundRecordEntity r : localRefunds) {
            if (matchedRefundIds.contains(r.getId())) {
                continue;
            }
            if (isInsideCoreWindow(r.getRefundedAt(), graceMinutes, coreStart, coreEnd)) {
                String dedupKey = "REFUND:" + r.getRefundNo() + ":CHANNEL_MISSING";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.REFUND,
                        DiscrepancyType.CHANNEL_MISSING,
                        dedupKey,
                        r.getRefundNo(),
                        r.getOrderNo(),
                        r.getChannelRefundNo(),
                        r.getAmount(),
                        null,
                        r.getStatus(),
                        null,
                        null,
                        "Local SUCCEEDED refund missing from channel bill for " + billDate));
            }
        }

        // Upsert discrepancies idempotently by (batch_id, dedup_key)
        List<ReconciliationDiscrepancyEntity> existingList = discrepancyMapper.findByBatchId(batch.getId());
        Map<String, ReconciliationDiscrepancyEntity> existingByKey = new HashMap<>();
        for (ReconciliationDiscrepancyEntity e : existingList) {
            existingByKey.put(e.getDedupKey(), e);
        }

        for (CandidateDiscrepancy c : candidates.values()) {
            ReconciliationDiscrepancyEntity existing = existingByKey.get(c.dedupKey());
            if (existing == null) {
                ReconciliationDiscrepancyEntity entity = new ReconciliationDiscrepancyEntity();
                entity.setDiscrepancyNo(generateNo("DSC", now));
                entity.setBatchId(batch.getId());
                entity.setChannel(channel);
                entity.setMerchantId(merchantId);
                entity.setBillDate(billDate);
                entity.setCurrency(normalizedCurrency);
                entity.setBizType(c.bizType().name());
                entity.setDiscrepancyType(c.discrepancyType().name());
                entity.setDedupKey(c.dedupKey());
                entity.setLocalBizNo(c.localBizNo());
                entity.setOrderNo(c.orderNo());
                entity.setChannelTradeNo(c.channelTradeNo());
                entity.setLocalAmount(c.localAmount());
                entity.setChannelAmount(c.channelAmount());
                entity.setLocalStatus(c.localStatus());
                entity.setChannelStatus(c.channelStatus());
                entity.setChannelOccurredAt(c.channelOccurredAt());
                entity.setDetail(truncate(c.detail(), 500));
                entity.setStatus(DiscrepancyStatus.OPEN.name());
                entity.setVersion(0L);
                entity.setCreatedAt(nowUtc);
                entity.setUpdatedAt(nowUtc);
                discrepancyMapper.insert(entity);
            } else if (DiscrepancyStatus.OPEN.name().equals(existing.getStatus())) {
                existing.setLocalBizNo(c.localBizNo());
                existing.setOrderNo(c.orderNo());
                existing.setChannelTradeNo(c.channelTradeNo());
                existing.setLocalAmount(c.localAmount());
                existing.setChannelAmount(c.channelAmount());
                existing.setLocalStatus(c.localStatus());
                existing.setChannelStatus(c.channelStatus());
                existing.setChannelOccurredAt(c.channelOccurredAt());
                existing.setDetail(truncate(c.detail(), 500));
                existing.setUpdatedAt(nowUtc);
                discrepancyMapper.updateById(existing);
            }
        }

        // Auto-clear previously OPEN discrepancies that are no longer present on rerun
        for (ReconciliationDiscrepancyEntity existing : existingList) {
            if (DiscrepancyStatus.OPEN.name().equals(existing.getStatus())
                    && !candidates.containsKey(existing.getDedupKey())) {
                String before = existing.getStatus();
                existing.setStatus(DiscrepancyStatus.RESOLVED.name());
                existing.setResolutionAction(ResolutionActionType.AUTO_CLEARED_ON_RERUN.name());
                existing.setResolutionNote("Cleared automatically on bill rerun");
                existing.setResolvedBy(operatorId);
                existing.setResolvedAt(nowUtc);
                existing.setVersion(existing.getVersion() + 1);
                existing.setUpdatedAt(nowUtc);
                discrepancyMapper.updateById(existing);

                insertAction(existing.getId(), existing.getDiscrepancyNo(),
                        ResolutionActionType.AUTO_CLEARED_ON_RERUN.name(),
                        operatorId, before, DiscrepancyStatus.RESOLVED.name(),
                        "SUCCEEDED", "Cleared automatically on bill rerun", nowUtc);
            }
        }

        int openCount = (int) discrepancyMapper.findByBatchId(batch.getId()).stream()
                .filter(d -> DiscrepancyStatus.OPEN.name().equals(d.getStatus()))
                .count();

        batch.setStatus(ReconciliationBatchStatus.COMPLETED.name());
        batch.setBillDigest(computeDigest(billRecords));
        batch.setTotalBillRecords(billRecords.size());
        batch.setTotalLocalRecords(localPayments.size() + localRefunds.size());
        batch.setMatchedCount(matchedCount);
        batch.setDiscrepancyCount(openCount);
        batch.setRunCount(batch.getRunCount() + 1);
        batch.setCompletedAt(nowUtc);
        batch.setUpdatedAt(nowUtc);
        batchMapper.updateById(batch);
        return batch;
    }

    @Transactional
    public ReconciliationDiscrepancyEntity resolveDiscrepancy(String discrepancyNo,
                                                              ResolutionActionType actionType,
                                                              String note,
                                                              long operatorId) {
        if (actionType == ResolutionActionType.AUTO_CLEARED_ON_RERUN) {
            throw TradeException.badRequest("INVALID_RESOLUTION_ACTION",
                    "AUTO_CLEARED_ON_RERUN cannot be invoked manually");
        }

        ReconciliationDiscrepancyEntity d = discrepancyMapper.findByDiscrepancyNoForUpdate(discrepancyNo);
        if (d == null) {
            throw TradeException.notFound("DISCREPANCY_NOT_FOUND",
                    "Reconciliation discrepancy not found: " + discrepancyNo);
        }
        if (!DiscrepancyStatus.OPEN.name().equals(d.getStatus())) {
            throw TradeException.conflict("DISCREPANCY_ALREADY_RESOLVED",
                    "Discrepancy is already " + d.getStatus() + ": " + discrepancyNo);
        }

        Instant now = now();
        LocalDateTime nowUtc = toUtc(now);
        String beforeStatus = d.getStatus();
        DiscrepancyType discType = DiscrepancyType.valueOf(d.getDiscrepancyType());
        ReconciliationBizType bizType = ReconciliationBizType.valueOf(d.getBizType());

        if (actionType == ResolutionActionType.COMPENSATE_PAYMENT) {
            if (bizType != ReconciliationBizType.PAYMENT
                    || discType != DiscrepancyType.STATUS_LAG
                    || d.getLocalBizNo() == null
                    || d.getLocalAmount() == null
                    || d.getChannelAmount() == null
                    || !Objects.equals(d.getLocalAmount(), d.getChannelAmount())) {
                String rejectReason = "Auto payment compensation only allowed for exact-amount PAYMENT STATUS_LAG; actual="
                        + bizType + "/" + discType;
                throw TradeException.conflict("RECONCILIATION_AUTO_COMPENSATE_FORBIDDEN", rejectReason);
            }

            PaymentTxService.PaymentConfirmResult confirmResult = paymentTxService.confirmPaymentSucceeded(
                    d.getLocalBizNo(),
                    d.getChannel(),
                    d.getMerchantId(),
                    d.getChannelTradeNo(),
                    d.getChannelAmount(),
                    d.getCurrency(),
                    toInstant(d.getChannelOccurredAt()),
                    null);

            if (confirmResult.outcome() == PaymentTxService.PaymentConfirmOutcome.PAID_AFTER_CLOSED) {
                String rejectReason = "Order is already CLOSED; recorded PAID_AFTER_CLOSED exception, manual handling required";
                throw TradeException.conflict("RECONCILIATION_PAID_AFTER_CLOSED", rejectReason);
            }

            String effectiveNote = isBlank(note)
                    ? "Compensated payment via PaymentTxService (" + confirmResult.outcome() + ")"
                    : note.trim();
            return markDiscrepancyFinished(d, DiscrepancyStatus.RESOLVED, actionType,
                    effectiveNote, operatorId, nowUtc);
        }

        if (actionType == ResolutionActionType.COMPENSATE_REFUND) {
            if (bizType != ReconciliationBizType.REFUND
                    || discType != DiscrepancyType.STATUS_LAG
                    || d.getLocalBizNo() == null
                    || d.getLocalAmount() == null
                    || d.getChannelAmount() == null
                    || !Objects.equals(d.getLocalAmount(), d.getChannelAmount())) {
                String rejectReason = "Auto refund compensation only allowed for exact-amount REFUND STATUS_LAG; actual="
                        + bizType + "/" + discType;
                throw TradeException.conflict("RECONCILIATION_AUTO_COMPENSATE_FORBIDDEN", rejectReason);
            }

            paymentTxService.confirmChannelRefundSucceeded(
                    d.getLocalBizNo(),
                    d.getChannel(),
                    d.getMerchantId(),
                    d.getChannelTradeNo(),
                    d.getChannelAmount(),
                    d.getCurrency(),
                    toInstant(d.getChannelOccurredAt()),
                    null);

            String effectiveNote = isBlank(note)
                    ? "Compensated refund via PaymentTxService"
                    : note.trim();
            return markDiscrepancyFinished(d, DiscrepancyStatus.RESOLVED, actionType,
                    effectiveNote, operatorId, nowUtc);
        }

        // MANUAL_RESOLVE or MARK_IGNORED
        if (isBlank(note)) {
            throw TradeException.badRequest("RESOLUTION_NOTE_REQUIRED",
                    "A non-blank note is required for " + actionType);
        }
        DiscrepancyStatus targetStatus = actionType == ResolutionActionType.MARK_IGNORED
                ? DiscrepancyStatus.IGNORED
                : DiscrepancyStatus.RESOLVED;
        return markDiscrepancyFinished(d, targetStatus, actionType, note.trim(), operatorId, nowUtc);
    }

    private ReconciliationDiscrepancyEntity markDiscrepancyFinished(ReconciliationDiscrepancyEntity d,
                                                                    DiscrepancyStatus targetStatus,
                                                                    ResolutionActionType actionType,
                                                                    String note,
                                                                    long operatorId,
                                                                    LocalDateTime nowUtc) {
        String before = d.getStatus();
        d.setStatus(targetStatus.name());
        d.setResolutionAction(actionType.name());
        d.setResolutionNote(truncate(note, 500));
        d.setResolvedBy(operatorId);
        d.setResolvedAt(nowUtc);
        d.setVersion(d.getVersion() + 1);
        d.setUpdatedAt(nowUtc);
        discrepancyMapper.updateById(d);

        insertAction(d.getId(), d.getDiscrepancyNo(), actionType.name(),
                operatorId, before, targetStatus.name(), "SUCCEEDED", note, nowUtc);

        // Refresh open discrepancy count on parent batch
        ReconciliationBatchEntity batch = batchMapper.selectById(d.getBatchId());
        if (batch != null) {
            int openCount = (int) discrepancyMapper.findByBatchId(batch.getId()).stream()
                    .filter(item -> DiscrepancyStatus.OPEN.name().equals(item.getStatus()))
                    .count();
            batch.setDiscrepancyCount(openCount);
            batch.setUpdatedAt(nowUtc);
            batchMapper.updateById(batch);
        }
        return d;
    }

    private int reconcilePaymentBills(String channel,
                                      String merchantId,
                                      String currency,
                                      List<ChannelBillRecord> bills,
                                      Set<Long> matchedPaymentIds,
                                      Map<String, CandidateDiscrepancy> candidates) {
        Map<String, Integer> localNoCounts = new HashMap<>();
        Map<String, Integer> channelNoCounts = new HashMap<>();
        for (ChannelBillRecord b : bills) {
            if (!isBlank(b.localBizNo())) {
                localNoCounts.merge(b.localBizNo(), 1, Integer::sum);
            }
            if (!isBlank(b.channelTradeNo())) {
                channelNoCounts.merge(b.channelTradeNo(), 1, Integer::sum);
            }
        }

        int matched = 0;
        for (ChannelBillRecord b : bills) {
            LocalDateTime occurredUtc = toUtc(b.occurredAt());
            String primaryKey = !isBlank(b.localBizNo()) ? b.localBizNo()
                    : (!isBlank(b.channelTradeNo()) ? b.channelTradeNo() : "NO_KEY_" + b.amount() + "_" + b.occurredAt());

            boolean isDuplicate = (!isBlank(b.localBizNo()) && localNoCounts.getOrDefault(b.localBizNo(), 0) > 1)
                    || (!isBlank(b.channelTradeNo()) && channelNoCounts.getOrDefault(b.channelTradeNo(), 0) > 1);
            if (isDuplicate) {
                PaymentRecordEntity existingLocal = findPaymentSafely(channel, merchantId, b);
                if (existingLocal != null) {
                    matchedPaymentIds.add(existingLocal.getId());
                }
                String dedupKey = "PAYMENT:" + primaryKey + ":DUPLICATE_BILL_RECORD";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.PAYMENT,
                        DiscrepancyType.DUPLICATE_BILL_RECORD,
                        dedupKey,
                        b.localBizNo(),
                        b.orderNo() != null ? b.orderNo() : (existingLocal == null ? null : existingLocal.getOrderNo()),
                        b.channelTradeNo(),
                        existingLocal == null ? null : existingLocal.getAmount(),
                        b.amount(),
                        existingLocal == null ? null : existingLocal.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "Duplicate payment bill rows detected for key=" + primaryKey));
                continue;
            }

            if (!currency.equalsIgnoreCase(b.currency())) {
                String dedupKey = "PAYMENT:" + primaryKey + ":UNMATCHED_AMBIGUOUS";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.PAYMENT,
                        DiscrepancyType.UNMATCHED_AMBIGUOUS,
                        dedupKey,
                        b.localBizNo(),
                        b.orderNo(),
                        b.channelTradeNo(),
                        null,
                        b.amount(),
                        null,
                        b.channelStatus(),
                        occurredUtc,
                        "Bill currency " + b.currency() + " does not match batch currency " + currency));
                continue;
            }

            if (isBlank(b.localBizNo()) && isBlank(b.channelTradeNo())) {
                String dedupKey = "PAYMENT:" + primaryKey + ":UNMATCHED_AMBIGUOUS";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.PAYMENT,
                        DiscrepancyType.UNMATCHED_AMBIGUOUS,
                        dedupKey,
                        null,
                        b.orderNo(),
                        null,
                        null,
                        b.amount(),
                        null,
                        b.channelStatus(),
                        occurredUtc,
                        "Bill record missing both paymentNo and channelTradeNo"));
                continue;
            }

            PaymentRecordEntity byLocal = isBlank(b.localBizNo()) ? null
                    : paymentRecordMapper.findByPaymentNo(b.localBizNo());
            PaymentRecordEntity byChannel = isBlank(b.channelTradeNo()) ? null
                    : paymentRecordMapper.findByChannelTradeNo(channel, merchantId, b.channelTradeNo());

            if (byLocal != null && byChannel != null && !Objects.equals(byLocal.getId(), byChannel.getId())) {
                matchedPaymentIds.add(byLocal.getId());
                matchedPaymentIds.add(byChannel.getId());
                String dedupKey = "PAYMENT:" + primaryKey + ":UNMATCHED_AMBIGUOUS";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.PAYMENT,
                        DiscrepancyType.UNMATCHED_AMBIGUOUS,
                        dedupKey,
                        b.localBizNo(),
                        b.orderNo(),
                        b.channelTradeNo(),
                        byLocal.getAmount(),
                        b.amount(),
                        byLocal.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "paymentNo and channelTradeNo map to different local payment records"));
                continue;
            }

            PaymentRecordEntity local = byLocal != null ? byLocal : byChannel;
            if (local == null) {
                if ("SUCCEEDED".equalsIgnoreCase(b.channelStatus())) {
                    String dedupKey = "PAYMENT:" + primaryKey + ":LOCAL_MISSING";
                    candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                            ReconciliationBizType.PAYMENT,
                            DiscrepancyType.LOCAL_MISSING,
                            dedupKey,
                            b.localBizNo(),
                            b.orderNo(),
                            b.channelTradeNo(),
                            null,
                            b.amount(),
                            null,
                            b.channelStatus(),
                            occurredUtc,
                            "Channel SUCCEEDED payment not found in local payment_record"));
                }
                continue;
            }

            matchedPaymentIds.add(local.getId());

            if (!channel.equals(local.getChannel())
                    || !merchantId.equals(local.getMerchantId())
                    || !currency.equalsIgnoreCase(local.getCurrency())) {
                String dedupKey = "PAYMENT:" + local.getPaymentNo() + ":UNMATCHED_AMBIGUOUS";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.PAYMENT,
                        DiscrepancyType.UNMATCHED_AMBIGUOUS,
                        dedupKey,
                        local.getPaymentNo(),
                        local.getOrderNo(),
                        b.channelTradeNo(),
                        local.getAmount(),
                        b.amount(),
                        local.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "Local payment scope (" + local.getChannel() + "/" + local.getMerchantId() + "/" + local.getCurrency()
                                + ") differs from bill scope"));
                continue;
            }

            if (!isBlank(local.getChannelTradeNo()) && !isBlank(b.channelTradeNo())
                    && !local.getChannelTradeNo().equals(b.channelTradeNo())) {
                String dedupKey = "PAYMENT:" + local.getPaymentNo() + ":UNMATCHED_AMBIGUOUS";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.PAYMENT,
                        DiscrepancyType.UNMATCHED_AMBIGUOUS,
                        dedupKey,
                        local.getPaymentNo(),
                        local.getOrderNo(),
                        b.channelTradeNo(),
                        local.getAmount(),
                        b.amount(),
                        local.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "Channel trade no conflict: local=" + local.getChannelTradeNo() + ", bill=" + b.channelTradeNo()));
                continue;
            }

            if (!"SUCCEEDED".equalsIgnoreCase(b.channelStatus())) {
                if (PaymentStatus.SUCCEEDED.name().equals(local.getStatus())) {
                    String dedupKey = "PAYMENT:" + local.getPaymentNo() + ":UNMATCHED_AMBIGUOUS";
                    candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                            ReconciliationBizType.PAYMENT,
                            DiscrepancyType.UNMATCHED_AMBIGUOUS,
                            dedupKey,
                            local.getPaymentNo(),
                            local.getOrderNo(),
                            b.channelTradeNo(),
                            local.getAmount(),
                            b.amount(),
                            local.getStatus(),
                            b.channelStatus(),
                            occurredUtc,
                            "Local payment is SUCCEEDED while channel bill status is " + b.channelStatus()));
                } else {
                    matched++;
                }
                continue;
            }

            if (local.getAmount() != b.amount()) {
                String dedupKey = "PAYMENT:" + local.getPaymentNo() + ":AMOUNT_MISMATCH";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.PAYMENT,
                        DiscrepancyType.AMOUNT_MISMATCH,
                        dedupKey,
                        local.getPaymentNo(),
                        local.getOrderNo(),
                        b.channelTradeNo(),
                        local.getAmount(),
                        b.amount(),
                        local.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "Payment amount mismatch: local=" + local.getAmount() + ", channel=" + b.amount()));
                continue;
            }

            PaymentStatus localStatus = PaymentStatus.valueOf(local.getStatus());
            if (localStatus == PaymentStatus.SUCCEEDED) {
                matched++;
            } else if (localStatus == PaymentStatus.PENDING || localStatus == PaymentStatus.VERIFYING) {
                String dedupKey = "PAYMENT:" + local.getPaymentNo() + ":STATUS_LAG";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.PAYMENT,
                        DiscrepancyType.STATUS_LAG,
                        dedupKey,
                        local.getPaymentNo(),
                        local.getOrderNo(),
                        b.channelTradeNo(),
                        local.getAmount(),
                        b.amount(),
                        local.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "Channel SUCCEEDED payment while local status is " + localStatus));
            } else {
                String dedupKey = "PAYMENT:" + local.getPaymentNo() + ":UNMATCHED_AMBIGUOUS";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.PAYMENT,
                        DiscrepancyType.UNMATCHED_AMBIGUOUS,
                        dedupKey,
                        local.getPaymentNo(),
                        local.getOrderNo(),
                        b.channelTradeNo(),
                        local.getAmount(),
                        b.amount(),
                        local.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "Channel SUCCEEDED payment conflicts with local terminal status " + localStatus));
            }
        }
        return matched;
    }

    private int reconcileRefundBills(String channel,
                                     String merchantId,
                                     String currency,
                                     List<ChannelBillRecord> bills,
                                     Set<Long> matchedRefundIds,
                                     Map<String, CandidateDiscrepancy> candidates) {
        Map<String, Integer> localNoCounts = new HashMap<>();
        Map<String, Integer> channelNoCounts = new HashMap<>();
        for (ChannelBillRecord b : bills) {
            if (!isBlank(b.localBizNo())) {
                localNoCounts.merge(b.localBizNo(), 1, Integer::sum);
            }
            if (!isBlank(b.channelTradeNo())) {
                channelNoCounts.merge(b.channelTradeNo(), 1, Integer::sum);
            }
        }

        int matched = 0;
        for (ChannelBillRecord b : bills) {
            LocalDateTime occurredUtc = toUtc(b.occurredAt());
            String primaryKey = !isBlank(b.localBizNo()) ? b.localBizNo()
                    : (!isBlank(b.channelTradeNo()) ? b.channelTradeNo() : "NO_KEY_" + b.amount() + "_" + b.occurredAt());

            boolean isDuplicate = (!isBlank(b.localBizNo()) && localNoCounts.getOrDefault(b.localBizNo(), 0) > 1)
                    || (!isBlank(b.channelTradeNo()) && channelNoCounts.getOrDefault(b.channelTradeNo(), 0) > 1);
            if (isDuplicate) {
                RefundRecordEntity existingLocal = findRefundSafely(channel, merchantId, b);
                if (existingLocal != null) {
                    matchedRefundIds.add(existingLocal.getId());
                }
                String dedupKey = "REFUND:" + primaryKey + ":DUPLICATE_BILL_RECORD";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.REFUND,
                        DiscrepancyType.DUPLICATE_BILL_RECORD,
                        dedupKey,
                        b.localBizNo(),
                        b.orderNo() != null ? b.orderNo() : (existingLocal == null ? null : existingLocal.getOrderNo()),
                        b.channelTradeNo(),
                        existingLocal == null ? null : existingLocal.getAmount(),
                        b.amount(),
                        existingLocal == null ? null : existingLocal.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "Duplicate refund bill rows detected for key=" + primaryKey));
                continue;
            }

            if (!currency.equalsIgnoreCase(b.currency())) {
                String dedupKey = "REFUND:" + primaryKey + ":UNMATCHED_AMBIGUOUS";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.REFUND,
                        DiscrepancyType.UNMATCHED_AMBIGUOUS,
                        dedupKey,
                        b.localBizNo(),
                        b.orderNo(),
                        b.channelTradeNo(),
                        null,
                        b.amount(),
                        null,
                        b.channelStatus(),
                        occurredUtc,
                        "Bill currency " + b.currency() + " does not match batch currency " + currency));
                continue;
            }

            if (isBlank(b.localBizNo()) && isBlank(b.channelTradeNo())) {
                String dedupKey = "REFUND:" + primaryKey + ":UNMATCHED_AMBIGUOUS";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.REFUND,
                        DiscrepancyType.UNMATCHED_AMBIGUOUS,
                        dedupKey,
                        null,
                        b.orderNo(),
                        null,
                        null,
                        b.amount(),
                        null,
                        b.channelStatus(),
                        occurredUtc,
                        "Refund bill record missing both refundNo and channelRefundNo"));
                continue;
            }

            RefundRecordEntity byLocal = isBlank(b.localBizNo()) ? null
                    : refundRecordMapper.findByRefundNo(b.localBizNo());
            RefundRecordEntity byChannel = isBlank(b.channelTradeNo()) ? null
                    : refundRecordMapper.findByChannelRefundNo(channel, merchantId, b.channelTradeNo());

            if (byLocal != null && byChannel != null && !Objects.equals(byLocal.getId(), byChannel.getId())) {
                matchedRefundIds.add(byLocal.getId());
                matchedRefundIds.add(byChannel.getId());
                String dedupKey = "REFUND:" + primaryKey + ":UNMATCHED_AMBIGUOUS";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.REFUND,
                        DiscrepancyType.UNMATCHED_AMBIGUOUS,
                        dedupKey,
                        b.localBizNo(),
                        b.orderNo(),
                        b.channelTradeNo(),
                        byLocal.getAmount(),
                        b.amount(),
                        byLocal.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "refundNo and channelRefundNo map to different local refund records"));
                continue;
            }

            RefundRecordEntity local = byLocal != null ? byLocal : byChannel;
            if (local == null) {
                if ("SUCCEEDED".equalsIgnoreCase(b.channelStatus())) {
                    String dedupKey = "REFUND:" + primaryKey + ":LOCAL_MISSING";
                    candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                            ReconciliationBizType.REFUND,
                            DiscrepancyType.LOCAL_MISSING,
                            dedupKey,
                            b.localBizNo(),
                            b.orderNo(),
                            b.channelTradeNo(),
                            null,
                            b.amount(),
                            null,
                            b.channelStatus(),
                            occurredUtc,
                            "Channel SUCCEEDED refund not found in local refund_record"));
                }
                continue;
            }

            matchedRefundIds.add(local.getId());

            if (!channel.equals(local.getChannel())
                    || !merchantId.equals(local.getMerchantId())
                    || !currency.equalsIgnoreCase(local.getCurrency())) {
                String dedupKey = "REFUND:" + local.getRefundNo() + ":UNMATCHED_AMBIGUOUS";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.REFUND,
                        DiscrepancyType.UNMATCHED_AMBIGUOUS,
                        dedupKey,
                        local.getRefundNo(),
                        local.getOrderNo(),
                        b.channelTradeNo(),
                        local.getAmount(),
                        b.amount(),
                        local.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "Local refund scope differs from bill scope"));
                continue;
            }

            if (!isBlank(local.getChannelRefundNo()) && !isBlank(b.channelTradeNo())
                    && !local.getChannelRefundNo().equals(b.channelTradeNo())) {
                String dedupKey = "REFUND:" + local.getRefundNo() + ":UNMATCHED_AMBIGUOUS";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.REFUND,
                        DiscrepancyType.UNMATCHED_AMBIGUOUS,
                        dedupKey,
                        local.getRefundNo(),
                        local.getOrderNo(),
                        b.channelTradeNo(),
                        local.getAmount(),
                        b.amount(),
                        local.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "Channel refund no conflict: local=" + local.getChannelRefundNo() + ", bill=" + b.channelTradeNo()));
                continue;
            }

            if (!"SUCCEEDED".equalsIgnoreCase(b.channelStatus())) {
                if (RefundRecordStatus.SUCCEEDED.name().equals(local.getStatus())) {
                    String dedupKey = "REFUND:" + local.getRefundNo() + ":UNMATCHED_AMBIGUOUS";
                    candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                            ReconciliationBizType.REFUND,
                            DiscrepancyType.UNMATCHED_AMBIGUOUS,
                            dedupKey,
                            local.getRefundNo(),
                            local.getOrderNo(),
                            b.channelTradeNo(),
                            local.getAmount(),
                            b.amount(),
                            local.getStatus(),
                            b.channelStatus(),
                            occurredUtc,
                            "Local refund is SUCCEEDED while channel bill status is " + b.channelStatus()));
                } else {
                    matched++;
                }
                continue;
            }

            if (local.getAmount() != b.amount()) {
                String dedupKey = "REFUND:" + local.getRefundNo() + ":AMOUNT_MISMATCH";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.REFUND,
                        DiscrepancyType.AMOUNT_MISMATCH,
                        dedupKey,
                        local.getRefundNo(),
                        local.getOrderNo(),
                        b.channelTradeNo(),
                        local.getAmount(),
                        b.amount(),
                        local.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "Refund amount mismatch: local=" + local.getAmount() + ", channel=" + b.amount()));
                continue;
            }

            RefundRecordStatus localStatus = RefundRecordStatus.valueOf(local.getStatus());
            if (localStatus == RefundRecordStatus.SUCCEEDED) {
                matched++;
            } else if (localStatus == RefundRecordStatus.PENDING || localStatus == RefundRecordStatus.VERIFYING) {
                String dedupKey = "REFUND:" + local.getRefundNo() + ":STATUS_LAG";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.REFUND,
                        DiscrepancyType.STATUS_LAG,
                        dedupKey,
                        local.getRefundNo(),
                        local.getOrderNo(),
                        b.channelTradeNo(),
                        local.getAmount(),
                        b.amount(),
                        local.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "Channel SUCCEEDED refund while local status is " + localStatus));
            } else {
                String dedupKey = "REFUND:" + local.getRefundNo() + ":UNMATCHED_AMBIGUOUS";
                candidates.putIfAbsent(dedupKey, new CandidateDiscrepancy(
                        ReconciliationBizType.REFUND,
                        DiscrepancyType.UNMATCHED_AMBIGUOUS,
                        dedupKey,
                        local.getRefundNo(),
                        local.getOrderNo(),
                        b.channelTradeNo(),
                        local.getAmount(),
                        b.amount(),
                        local.getStatus(),
                        b.channelStatus(),
                        occurredUtc,
                        "Channel SUCCEEDED refund conflicts with local status " + localStatus));
            }
        }
        return matched;
    }

    private PaymentRecordEntity findPaymentSafely(String channel, String merchantId, ChannelBillRecord b) {
        if (!isBlank(b.localBizNo())) {
            PaymentRecordEntity p = paymentRecordMapper.findByPaymentNo(b.localBizNo());
            if (p != null) {
                return p;
            }
        }
        if (!isBlank(b.channelTradeNo())) {
            return paymentRecordMapper.findByChannelTradeNo(channel, merchantId, b.channelTradeNo());
        }
        return null;
    }

    private RefundRecordEntity findRefundSafely(String channel, String merchantId, ChannelBillRecord b) {
        if (!isBlank(b.localBizNo())) {
            RefundRecordEntity r = refundRecordMapper.findByRefundNo(b.localBizNo());
            if (r != null) {
                return r;
            }
        }
        if (!isBlank(b.channelTradeNo())) {
            return refundRecordMapper.findByChannelRefundNo(channel, merchantId, b.channelTradeNo());
        }
        return null;
    }

    private void insertAction(long discrepancyId,
                              String discrepancyNo,
                              String actionType,
                              long operatorId,
                              String beforeStatus,
                              String afterStatus,
                              String outcome,
                              String note,
                              LocalDateTime nowUtc) {
        ReconciliationDiscrepancyActionEntity action = new ReconciliationDiscrepancyActionEntity();
        action.setDiscrepancyId(discrepancyId);
        action.setDiscrepancyNo(discrepancyNo);
        action.setActionType(actionType);
        action.setOperatorId(operatorId);
        action.setBeforeStatus(beforeStatus);
        action.setAfterStatus(afterStatus);
        action.setOutcome(outcome);
        action.setNote(truncate(note, 500));
        action.setCreatedAt(nowUtc);
        actionMapper.insert(action);
    }

    private static boolean isInsideCoreWindow(LocalDateTime timestamp,
                                              int graceMinutes,
                                              LocalDateTime coreStart,
                                              LocalDateTime coreEnd) {
        if (timestamp == null) {
            return true;
        }
        if (graceMinutes <= 0) {
            return true;
        }
        return !timestamp.isBefore(coreStart) && timestamp.isBefore(coreEnd);
    }

    private static String computeDigest(List<ChannelBillRecord> records) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            records.stream()
                    .map(r -> String.join("|",
                            r.bizType().name(),
                            nullToEmpty(r.localBizNo()),
                            nullToEmpty(r.channelTradeNo()),
                            String.valueOf(r.amount()),
                            nullToEmpty(r.currency()),
                            nullToEmpty(r.channelStatus()),
                            r.occurredAt() == null ? "" : r.occurredAt().toString()))
                    .sorted(Comparator.naturalOrder())
                    .forEach(s -> md.update((s + "\n").getBytes(StandardCharsets.UTF_8)));
            return HexFormat.of().formatHex(md.digest());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to compute bill digest", ex);
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    private static String generateNo(String prefix, Instant now) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        return prefix + NO_TIME.format(now) + suffix;
    }

    private static LocalDateTime toUtc(Instant instant) {
        return instant == null ? null
                : LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    private static Instant toInstant(LocalDateTime dt) {
        return dt == null ? null : dt.toInstant(ZoneOffset.UTC);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }
}
