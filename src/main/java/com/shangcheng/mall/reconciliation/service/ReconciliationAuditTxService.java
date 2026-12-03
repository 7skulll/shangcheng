package com.shangcheng.mall.reconciliation.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import com.shangcheng.mall.reconciliation.domain.ReconciliationDiscrepancyActionEntity;
import com.shangcheng.mall.reconciliation.mapper.ReconciliationDiscrepancyActionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReconciliationAuditTxService {

    private final ReconciliationDiscrepancyActionMapper actionMapper;
    private final Clock clock;

    public ReconciliationAuditTxService(ReconciliationDiscrepancyActionMapper actionMapper, Clock clock) {
        this.actionMapper = actionMapper;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordRejectedAction(long discrepancyId,
                                     String discrepancyNo,
                                     String actionType,
                                     long operatorId,
                                     String beforeStatus,
                                     String note) {
        LocalDateTime nowUtc = LocalDateTime.ofInstant(
                clock.instant().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
        ReconciliationDiscrepancyActionEntity action = new ReconciliationDiscrepancyActionEntity();
        action.setDiscrepancyId(discrepancyId);
        action.setDiscrepancyNo(discrepancyNo);
        action.setActionType(actionType);
        action.setOperatorId(operatorId);
        action.setBeforeStatus(beforeStatus);
        action.setAfterStatus(beforeStatus);
        action.setOutcome("REJECTED");
        action.setNote(truncate(note, 500));
        action.setCreatedAt(nowUtc);
        actionMapper.insert(action);
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }
}
