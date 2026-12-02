package com.shangcheng.mall.coupon.domain;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("coupon_campaign")
public class CouponCampaignEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private Long minSpendFen;
    private Long discountFen;
    private Integer totalCount;
    private Integer remainingCount;
    private LocalDateTime claimStartAt;
    private LocalDateTime claimEndAt;
    private LocalDateTime validFrom;
    private LocalDateTime validUntil;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Long getMinSpendFen() {
        return minSpendFen;
    }

    public void setMinSpendFen(Long minSpendFen) {
        this.minSpendFen = minSpendFen;
    }

    public Long getDiscountFen() {
        return discountFen;
    }

    public void setDiscountFen(Long discountFen) {
        this.discountFen = discountFen;
    }

    public Integer getTotalCount() {
        return totalCount;
    }

    public void setTotalCount(Integer totalCount) {
        this.totalCount = totalCount;
    }

    public Integer getRemainingCount() {
        return remainingCount;
    }

    public void setRemainingCount(Integer remainingCount) {
        this.remainingCount = remainingCount;
    }

    public LocalDateTime getClaimStartAt() {
        return claimStartAt;
    }

    public void setClaimStartAt(LocalDateTime claimStartAt) {
        this.claimStartAt = claimStartAt;
    }

    public LocalDateTime getClaimEndAt() {
        return claimEndAt;
    }

    public void setClaimEndAt(LocalDateTime claimEndAt) {
        this.claimEndAt = claimEndAt;
    }

    public LocalDateTime getValidFrom() {
        return validFrom;
    }

    public void setValidFrom(LocalDateTime validFrom) {
        this.validFrom = validFrom;
    }

    public LocalDateTime getValidUntil() {
        return validUntil;
    }

    public void setValidUntil(LocalDateTime validUntil) {
        this.validUntil = validUntil;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
