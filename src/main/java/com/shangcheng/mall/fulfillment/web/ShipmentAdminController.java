package com.shangcheng.mall.fulfillment.web;

import com.shangcheng.mall.fulfillment.service.FulfillmentService;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/orders")
public class ShipmentAdminController {

    private final FulfillmentService fulfillmentService;
    private final AuthContext authContext;

    public ShipmentAdminController(FulfillmentService fulfillmentService, AuthContext authContext) {
        this.fulfillmentService = fulfillmentService;
        this.authContext = authContext;
    }

    @PostMapping("/{orderNo}/ship")
    public FulfillmentDtos.ShipmentResponse ship(@PathVariable String orderNo,
                                                 @Valid @RequestBody FulfillmentDtos.ShipOrderRequest request) {
        AuthenticatedUser admin = authContext.requireRole(UserRole.ADMIN);
        return fulfillmentService.ship(admin.userId(), orderNo, request.carrier(), request.trackingNo());
    }
}
