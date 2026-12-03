package com.shangcheng.mall.points.service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.shangcheng.mall.messaging.api.OrderCompletedEvent;
import com.shangcheng.mall.messaging.api.OrderRefundedEvent;
import com.shangcheng.mall.messaging.api.TradeEventTypes;
import com.shangcheng.mall.messaging.mapper.MqConsumedEventMapper;
import com.shangcheng.mall.points.domain.PointsAccountEntity;
import com.shangcheng.mall.points.domain.PointsChangeType;
import com.shangcheng.mall.points.domain.PointsLedgerEntity;
import com.shangcheng.mall.points.mapper.PointsAccountMapper;
import com.shangcheng.mall.points.mapper.PointsLedgerMapper;
import com.shangcheng.mall.points.web.PointsDtos;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PointsService {

    private final MqConsumedEventMapper consumedEventMapper;
    private final PointsAccountMapper accountMapper;
    private final PointsLedgerMapper ledgerMapper;

    public PointsService(MqConsumedEventMapper consumedEventMapper,
                         PointsAccountMapper accountMapper,
                         PointsLedgerMapper ledgerMapper) {
        this.consumedEventMapper = consumedEventMapper;
        this.accountMapper = accountMapper;
        this.ledgerMapper = ledgerMapper;
    }

    @Transactional
    public boolean handleOrderCompleted(String consumerGroup, OrderCompletedEvent event) {
        LocalDateTime nowUtc = utcNow();
        int inserted = consumedEventMapper.insertIgnore(
                consumerGroup,
                event.eventId(),
                TradeEventTypes.ORDER_COMPLETED,
                event.orderNo(),
                nowUtc);
        if (inserted == 0) {
            return false;
        }

        PointsAccountEntity account = lockAccount(event.userId(), nowUtc);
        boolean alreadyRefunded = ledgerMapper.findByOrderNoAndChangeType(
                event.orderNo(), PointsChangeType.DEDUCT_ORDER_REFUNDED.name()) != null;
        long earned = alreadyRefunded ? 0L : Math.max(0L, event.payAmount() / 100L);
        if (earned > 0) {
            accountMapper.credit(event.userId(), earned, nowUtc);
        }
        long balanceAfter = account.getBalance() + earned;

        PointsLedgerEntity ledger = new PointsLedgerEntity();
        ledger.setUserId(event.userId());
        ledger.setOrderNo(event.orderNo());
        ledger.setEventId(event.eventId());
        ledger.setChangeType(PointsChangeType.EARN_ORDER_COMPLETED.name());
        ledger.setPointsDelta(earned);
        ledger.setBalanceAfter(balanceAfter);
        ledger.setRemark(alreadyRefunded
                ? "Order completed after refund consumption: " + event.orderNo()
                : "Order completed points earned: " + event.orderNo());
        ledger.setCreatedAt(nowUtc);
        ledgerMapper.insert(ledger);
        return true;
    }

    @Transactional
    public boolean handleOrderRefunded(String consumerGroup, OrderRefundedEvent event) {
        LocalDateTime nowUtc = utcNow();
        int inserted = consumedEventMapper.insertIgnore(
                consumerGroup,
                event.eventId(),
                TradeEventTypes.ORDER_REFUNDED,
                event.orderNo(),
                nowUtc);
        if (inserted == 0) {
            return false;
        }

        PointsAccountEntity account = lockAccount(event.userId(), nowUtc);
        PointsLedgerEntity earnedLedger = ledgerMapper.findByOrderNoAndChangeType(
                event.orderNo(), PointsChangeType.EARN_ORDER_COMPLETED.name());
        long earnedForOrder = (earnedLedger == null || earnedLedger.getPointsDelta() == null)
                ? 0L
                : Math.max(0L, earnedLedger.getPointsDelta());

        long currentBalance = Math.max(0L, account.getBalance());
        long deduct = Math.min(earnedForOrder, currentBalance);
        if (deduct > 0) {
            int updated = accountMapper.deductIfSufficient(event.userId(), deduct, nowUtc);
            if (updated != 1) {
                throw new IllegalStateException("Failed to deduct points for userId=" + event.userId());
            }
        }
        long balanceAfter = currentBalance - deduct;

        PointsLedgerEntity ledger = new PointsLedgerEntity();
        ledger.setUserId(event.userId());
        ledger.setOrderNo(event.orderNo());
        ledger.setEventId(event.eventId());
        ledger.setChangeType(PointsChangeType.DEDUCT_ORDER_REFUNDED.name());
        ledger.setPointsDelta(-deduct);
        ledger.setBalanceAfter(balanceAfter);
        ledger.setRemark("Order refunded points clawback: " + event.aftersaleNo());
        ledger.setCreatedAt(nowUtc);
        ledgerMapper.insert(ledger);
        return true;
    }

    private PointsAccountEntity lockAccount(long userId, LocalDateTime nowUtc) {
        // Serialize both handlers before their first ledger read.
        accountMapper.ensureAccount(userId, nowUtc);
        return accountMapper.findByUserIdForUpdate(userId);
    }

    @Transactional(readOnly = true)
    public PointsDtos.PointsAccountResponse getAccount(long userId) {
        PointsAccountEntity account = accountMapper.findByUserId(userId);
        if (account == null) {
            return new PointsDtos.PointsAccountResponse(userId, 0L, 0L, 0L, null);
        }
        return new PointsDtos.PointsAccountResponse(
                account.getUserId(),
                account.getBalance(),
                account.getTotalEarned(),
                account.getTotalDeducted(),
                account.getUpdatedAt() == null ? null : account.getUpdatedAt().toInstant(ZoneOffset.UTC));
    }

    @Transactional(readOnly = true)
    public List<PointsDtos.PointsLedgerItemResponse> getLedger(long userId, int offset, int limit) {
        int safeOffset = Math.max(0, offset);
        int safeLimit = Math.min(Math.max(1, limit), 100);
        return ledgerMapper.findByUserId(userId, safeOffset, safeLimit).stream()
                .map(l -> new PointsDtos.PointsLedgerItemResponse(
                        l.getId(),
                        l.getUserId(),
                        l.getOrderNo(),
                        l.getEventId(),
                        l.getChangeType(),
                        l.getPointsDelta(),
                        l.getBalanceAfter(),
                        l.getRemark(),
                        l.getCreatedAt() == null ? null : l.getCreatedAt().toInstant(ZoneOffset.UTC)))
                .toList();
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(Instant.now().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }
}
