package com.shangcheng.mall.inventory.api;

public record InventorySnapshot(long skuId, int availableQty, int reservedQty, long version) {
}
