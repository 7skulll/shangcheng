package com.shangcheng.mall.inventory.domain;

public class InsufficientInventoryException extends RuntimeException {

    private final long skuId;
    private final int requestedQuantity;

    public InsufficientInventoryException(long skuId, int requestedQuantity) {
        super("Insufficient inventory for skuId=" + skuId + ", requested=" + requestedQuantity);
        this.skuId = skuId;
        this.requestedQuantity = requestedQuantity;
    }

    public long getSkuId() {
        return skuId;
    }

    public int getRequestedQuantity() {
        return requestedQuantity;
    }
}
