package com.shangcheng.mall.inventory.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.shangcheng.mall.inventory.domain.InventoryActionType;

public interface InventoryApplicationService {

    InventorySnapshot initializeInventory(long skuId, int availableQty);

    Optional<InventorySnapshot> getInventory(long skuId);

    void reserveForOrder(String orderNo, List<SkuQuantity> items, Instant now);

    void confirmForOrder(String orderNo, List<SkuQuantity> items, Instant now);

    void releaseForOrder(String orderNo, List<SkuQuantity> items, Instant now);

    boolean restockForAftersale(String aftersaleNo, InventoryActionType actionType, List<SkuQuantity> items, Instant now);

    boolean hasAftersaleRestock(String aftersaleNo, InventoryActionType actionType);
}
