package com.shangcheng.mall.reconciliation.web;

import java.time.LocalDate;
import java.util.List;

import com.shangcheng.mall.reconciliation.service.ReconciliationService;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/reconciliation")
public class ReconciliationAdminController {

    private final ReconciliationService reconciliationService;
    private final AuthContext authContext;

    public ReconciliationAdminController(ReconciliationService reconciliationService,
                                         AuthContext authContext) {
        this.reconciliationService = reconciliationService;
        this.authContext = authContext;
    }

    @PostMapping("/batches/import")
    public ReconciliationDtos.BatchResponse importBill(
            @Valid @RequestBody ReconciliationDtos.ImportBillRequest request) {
        AuthenticatedUser admin = authContext.requireRole(UserRole.ADMIN);
        return reconciliationService.importAndReconcile(admin.userId(), request);
    }

    @PostMapping("/batches/fetch")
    public ReconciliationDtos.BatchResponse fetchBill(
            @Valid @RequestBody ReconciliationDtos.FetchBillRequest request) {
        AuthenticatedUser admin = authContext.requireRole(UserRole.ADMIN);
        return reconciliationService.fetchAndReconcile(admin.userId(), request);
    }

    @GetMapping("/batches")
    public List<ReconciliationDtos.BatchResponse> listBatches(
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) String merchantId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate billDate,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit) {
        authContext.requireRole(UserRole.ADMIN);
        return reconciliationService.listBatches(channel, merchantId, billDate, offset, limit);
    }

    @GetMapping("/batches/{batchNo}")
    public ReconciliationDtos.BatchResponse getBatch(@PathVariable String batchNo) {
        authContext.requireRole(UserRole.ADMIN);
        return reconciliationService.getBatch(batchNo);
    }

    @GetMapping("/discrepancies")
    public List<ReconciliationDtos.DiscrepancyResponse> listDiscrepancies(
            @RequestParam(required = false) String batchNo,
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) String merchantId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate billDate,
            @RequestParam(required = false) String bizType,
            @RequestParam(required = false) String discrepancyType,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit) {
        authContext.requireRole(UserRole.ADMIN);
        return reconciliationService.listDiscrepancies(
                batchNo, channel, merchantId, billDate, bizType, discrepancyType, status, offset, limit);
    }

    @GetMapping("/discrepancies/{discrepancyNo}")
    public ReconciliationDtos.DiscrepancyDetailResponse getDiscrepancy(@PathVariable String discrepancyNo) {
        authContext.requireRole(UserRole.ADMIN);
        return reconciliationService.getDiscrepancyDetail(discrepancyNo);
    }

    @PostMapping("/discrepancies/{discrepancyNo}/resolve")
    public ReconciliationDtos.DiscrepancyDetailResponse resolveDiscrepancy(
            @PathVariable String discrepancyNo,
            @Valid @RequestBody ReconciliationDtos.ResolveDiscrepancyRequest request) {
        AuthenticatedUser admin = authContext.requireRole(UserRole.ADMIN);
        return reconciliationService.resolveDiscrepancy(admin.userId(), discrepancyNo, request);
    }
}
