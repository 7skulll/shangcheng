package com.shangcheng.mall.aftersale.web;

import java.util.List;

import com.shangcheng.mall.aftersale.service.AftersaleService;
import com.shangcheng.mall.user.api.AuthContext;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/aftersales")
public class AftersaleController {

    private final AftersaleService aftersaleService;
    private final AuthContext authContext;

    public AftersaleController(AftersaleService aftersaleService, AuthContext authContext) {
        this.aftersaleService = aftersaleService;
        this.authContext = authContext;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AftersaleDtos.AftersaleResponse apply(
            @Valid @RequestBody AftersaleDtos.CreateAftersaleRequest request) {
        long userId = authContext.requireCurrentUserId();
        return aftersaleService.apply(userId, request.orderNo(), request.type(), request.reason());
    }

    @GetMapping
    public List<AftersaleDtos.AftersaleResponse> list(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit) {
        long userId = authContext.requireCurrentUserId();
        return aftersaleService.listOwn(userId, status, offset, limit);
    }

    @GetMapping("/{aftersaleNo}")
    public AftersaleDtos.AftersaleResponse get(@PathVariable String aftersaleNo) {
        long userId = authContext.requireCurrentUserId();
        return aftersaleService.getOwn(userId, aftersaleNo);
    }

    @PostMapping("/{aftersaleNo}/return-shipment")
    public AftersaleDtos.AftersaleResponse submitReturnShipment(
            @PathVariable String aftersaleNo,
            @Valid @RequestBody AftersaleDtos.ReturnShipmentRequest request) {
        long userId = authContext.requireCurrentUserId();
        return aftersaleService.submitReturnShipment(userId, aftersaleNo,
                request.carrier(), request.trackingNo());
    }
}
