package com.shangcheng.mall.reconciliation.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("reconciliation_batch")
public class ReconciliationBatchEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String batchNo;
    private String channel;
    private String merchantId;
    private LocalDate billDate;
    private String currency;
    private String status;
    private Integer windowGraceMinutes;
    private String billDigest;
    private Integer totalBillRecords;
    private Integer totalLocalRecords;
    private Integer matchedCount;
    private Integer discrepancyCount;
    private Integer runCount;
    private Long lastOperatorId;
    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getBatchNo() {
        return batchNo;
    }

    public void setBatchNo(String batchNo) {
        this.batchNo = batchNo;
    }

    public String getChannel() {
        return channel;
    }

    public void setChannel(String channel) {
        this.channel = channel;
    }

    public String getMerchantId() {
        return merchantId;
    }

    public void setMerchantId(String merchantId) {
        this.merchantId = merchantId;
    }

    public LocalDate getBillDate() {
        return billDate;
    }

    public void setBillDate(LocalDate billDate) {
        this.billDate = billDate;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getWindowGraceMinutes() {
        return windowGraceMinutes;
    }

    public void setWindowGraceMinutes(Integer windowGraceMinutes) {
        this.windowGraceMinutes = windowGraceMinutes;
    }

    public String getBillDigest() {
        return billDigest;
    }

    public void setBillDigest(String billDigest) {
        this.billDigest = billDigest;
    }

    public Integer getTotalBillRecords() {
        return totalBillRecords;
    }

    public void setTotalBillRecords(Integer totalBillRecords) {
        this.totalBillRecords = totalBillRecords;
    }

    public Integer getTotalLocalRecords() {
        return totalLocalRecords;
    }

    public void setTotalLocalRecords(Integer totalLocalRecords) {
        this.totalLocalRecords = totalLocalRecords;
    }

    public Integer getMatchedCount() {
        return matchedCount;
    }

    public void setMatchedCount(Integer matchedCount) {
        this.matchedCount = matchedCount;
    }

    public Integer getDiscrepancyCount() {
        return discrepancyCount;
    }

    public void setDiscrepancyCount(Integer discrepancyCount) {
        this.discrepancyCount = discrepancyCount;
    }

    public Integer getRunCount() {
        return runCount;
    }

    public void setRunCount(Integer runCount) {
        this.runCount = runCount;
    }

    public Long getLastOperatorId() {
        return lastOperatorId;
    }

    public void setLastOperatorId(Long lastOperatorId) {
        this.lastOperatorId = lastOperatorId;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(LocalDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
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
