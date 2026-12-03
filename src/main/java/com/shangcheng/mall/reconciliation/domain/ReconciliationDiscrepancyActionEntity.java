package com.shangcheng.mall.reconciliation.domain;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("reconciliation_discrepancy_action")
public class ReconciliationDiscrepancyActionEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long discrepancyId;
    private String discrepancyNo;
    private String actionType;
    private Long operatorId;
    private String beforeStatus;
    private String afterStatus;
    private String outcome;
    private String note;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getDiscrepancyId() {
        return discrepancyId;
    }

    public void setDiscrepancyId(Long discrepancyId) {
        this.discrepancyId = discrepancyId;
    }

    public String getDiscrepancyNo() {
        return discrepancyNo;
    }

    public void setDiscrepancyNo(String discrepancyNo) {
        this.discrepancyNo = discrepancyNo;
    }

    public String getActionType() {
        return actionType;
    }

    public void setActionType(String actionType) {
        this.actionType = actionType;
    }

    public Long getOperatorId() {
        return operatorId;
    }

    public void setOperatorId(Long operatorId) {
        this.operatorId = operatorId;
    }

    public String getBeforeStatus() {
        return beforeStatus;
    }

    public void setBeforeStatus(String beforeStatus) {
        this.beforeStatus = beforeStatus;
    }

    public String getAfterStatus() {
        return afterStatus;
    }

    public void setAfterStatus(String afterStatus) {
        this.afterStatus = afterStatus;
    }

    public String getOutcome() {
        return outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
