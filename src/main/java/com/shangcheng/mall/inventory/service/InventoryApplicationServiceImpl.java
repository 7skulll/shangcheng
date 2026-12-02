package com.shangcheng.mall.inventory.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.inventory.api.InventorySnapshot;
import com.shangcheng.mall.inventory.api.SkuQuantity;
import com.shangcheng.mall.inventory.domain.InsufficientInventoryException;
import com.shangcheng.mall.inventory.domain.InventoryActionType;
import com.shangcheng.mall.inventory.domain.InventoryLedgerEntity;
import com.shangcheng.mall.inventory.domain.InventoryStateException;
import com.shangcheng.mall.inventory.domain.SkuInventoryEntity;
import com.shangcheng.mall.inventory.mapper.InventoryLedgerMapper;
import com.shangcheng.mall.inventory.mapper.SkuInventoryMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InventoryApplicationServiceImpl implements InventoryApplicationService {

    private final SkuInventoryMapper inventoryMapper;
    private final InventoryLedgerMapper ledgerMapper;
    private final Clock clock;

    public InventoryApplicationServiceImpl(SkuInventoryMapper inventoryMapper,
                                           InventoryLedgerMapper ledgerMapper,
                                           Clock clock) {
        this.inventoryMapper = inventoryMapper;
        this.ledgerMapper = ledgerMapper;
        this.clock = clock;
    }

    @Override
    @Transactional
    public InventorySnapshot initializeInventory(long skuId, int availableQty) {
        if (skuId <= 0) {
            throw new IllegalArgumentException("skuId must be positive");
        }
        if (availableQty < 0) {
            throw new IllegalArgumentException("availableQty must not be negative");
        }
        LocalDateTime now = toUtcDateTime(clock.instant());
        SkuInventoryEntity existing = inventoryMapper.selectById(skuId);
        int availableDelta;
        if (existing == null) {
            SkuInventoryEntity entity = new SkuInventoryEntity();
            entity.setSkuId(skuId);
            entity.setAvailableQty(availableQty);
            entity.setReservedQty(0);
            entity.setVersion(0L);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            inventoryMapper.insert(entity);
            availableDelta = availableQty;
        } else {
            int updated = inventoryMapper.resetUnreserved(skuId, availableQty, now);
            if (updated != 1) {
                throw new InventoryStateException("Cannot re-initialize inventory with active reservations for skuId=" + skuId);
            }
            availableDelta = availableQty - existing.getAvailableQty();
        }
        recordLedger("INIT:" + UUID.randomUUID(), skuId, InventoryActionType.INIT,
                availableQty, availableDelta, 0, now);
        SkuInventoryEntity current = inventoryMapper.selectById(skuId);
        return toSnapshot(current);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<InventorySnapshot> getInventory(long skuId) {
        return Optional.ofNullable(inventoryMapper.selectById(skuId)).map(this::toSnapshot);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserveForOrder(String orderNo, List<SkuQuantity> items, Instant now) {
        LocalDateTime timestamp = toUtcDateTime(now);
        for (SkuQuantity item : sortBySkuId(items)) {
            int updated = inventoryMapper.reserve(item.skuId(), item.quantity(), timestamp);
            if (updated != 1) {
                throw new InsufficientInventoryException(item.skuId(), item.quantity());
            }
            recordLedger(orderNo, item.skuId(), InventoryActionType.RESERVE,
                    item.quantity(), -item.quantity(), item.quantity(), timestamp);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void confirmForOrder(String orderNo, List<SkuQuantity> items, Instant now) {
        LocalDateTime timestamp = toUtcDateTime(now);
        for (SkuQuantity item : sortBySkuId(items)) {
            int updated = inventoryMapper.confirm(item.skuId(), item.quantity(), timestamp);
            if (updated != 1) {
                throw new InventoryStateException(
                        "Failed to confirm reserved inventory for orderNo=" + orderNo + ", skuId=" + item.skuId());
            }
            recordLedger(orderNo, item.skuId(), InventoryActionType.CONFIRM,
                    item.quantity(), 0, -item.quantity(), timestamp);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseForOrder(String orderNo, List<SkuQuantity> items, Instant now) {
        LocalDateTime timestamp = toUtcDateTime(now);
        for (SkuQuantity item : sortBySkuId(items)) {
            int updated = inventoryMapper.release(item.skuId(), item.quantity(), timestamp);
            if (updated != 1) {
                throw new InventoryStateException(
                        "Failed to release reserved inventory for orderNo=" + orderNo + ", skuId=" + item.skuId());
            }
            recordLedger(orderNo, item.skuId(), InventoryActionType.RELEASE,
                    item.quantity(), item.quantity(), -item.quantity(), timestamp);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean restockForAftersale(String aftersaleNo,
                                       InventoryActionType actionType,
                                       List<SkuQuantity> items,
                                       Instant now) {
        if (aftersaleNo == null || aftersaleNo.isBlank()) {
            throw new IllegalArgumentException("aftersaleNo must not be blank");
        }
        if (actionType != InventoryActionType.REFUND_RESTOCK && actionType != InventoryActionType.RETURN_RESTOCK) {
            throw new IllegalArgumentException("Unsupported restock actionType: " + actionType);
        }
        LocalDateTime timestamp = toUtcDateTime(now);
        boolean anyRestocked = false;
        for (SkuQuantity item : sortBySkuId(items)) {
            int inserted = ledgerMapper.insertIgnore(
                    aftersaleNo, item.skuId(), actionType.name(),
                    item.quantity(), item.quantity(), 0, timestamp);
            if (inserted == 1) {
                int updated = inventoryMapper.restock(item.skuId(), item.quantity(), timestamp);
                if (updated != 1) {
                    throw new InventoryStateException(
                            "Failed to restock sold inventory for aftersaleNo=" + aftersaleNo + ", skuId=" + item.skuId());
                }
                anyRestocked = true;
            }
        }
        return anyRestocked;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasAftersaleRestock(String aftersaleNo, InventoryActionType actionType) {
        return ledgerMapper.countByBizNoAndActionType(aftersaleNo, actionType.name()) > 0;
    }

    private List<SkuQuantity> sortBySkuId(List<SkuQuantity> items) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("items must not be empty");
        }
        return items.stream()
                .sorted(Comparator.comparingLong(SkuQuantity::skuId))
                .toList();
    }

    private void recordLedger(String bizNo, long skuId, InventoryActionType actionType,
                              int quantity, int availableDelta, int reservedDelta, LocalDateTime now) {
        InventoryLedgerEntity ledger = new InventoryLedgerEntity();
        ledger.setBizNo(bizNo);
        ledger.setSkuId(skuId);
        ledger.setActionType(actionType.name());
        ledger.setQuantity(quantity);
        ledger.setAvailableDelta(availableDelta);
        ledger.setReservedDelta(reservedDelta);
        ledger.setCreatedAt(now);
        ledgerMapper.insert(ledger);
    }

    private InventorySnapshot toSnapshot(SkuInventoryEntity entity) {
        return new InventorySnapshot(
                entity.getSkuId(),
                entity.getAvailableQty(),
                entity.getReservedQty(),
                entity.getVersion());
    }

    private static LocalDateTime toUtcDateTime(Instant instant) {
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }
}
