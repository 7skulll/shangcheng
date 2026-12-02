package com.shangcheng.mall.inventory.domain;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("inventory_ledger")
public class InventoryLedgerEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String bizNo;
    private Long skuId;
    private String actionType;
    private Integer quantity;
    private Integer availableDelta;
    private Integer reservedDelta;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getBizNo() {
        return bizNo;
    }

    public void setBizNo(String bizNo) {
        this.bizNo = bizNo;
    }

    public Long getSkuId() {
        return skuId;
    }

    public void setSkuId(Long skuId) {
        this.skuId = skuId;
    }

    public String getActionType() {
        return actionType;
    }

    public void setActionType(String actionType) {
        this.actionType = actionType;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public Integer getAvailableDelta() {
        return availableDelta;
    }

    public void setAvailableDelta(Integer availableDelta) {
        this.availableDelta = availableDelta;
    }

    public Integer getReservedDelta() {
        return reservedDelta;
    }

    public void setReservedDelta(Integer reservedDelta) {
        this.reservedDelta = reservedDelta;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
