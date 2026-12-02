package com.shangcheng.mall.fulfillment.web;

import com.shangcheng.mall.fulfillment.service.FulfillmentService;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderShipmentController {

    private final FulfillmentService fulfillmentService;
    private final AuthContext authContext;

    public OrderShipmentController(FulfillmentService fulfillmentService, AuthContext authContext) {
        this.fulfillmentService = fulfillmentService;
        this.authContext = authContext;
    }

    @PostMapping("/{orderNo}/confirm-receipt")
    public FulfillmentDtos.ShipmentResponse confirmReceipt(@PathVariable String orderNo) {
        long userId = authContext.requireCurrentUserId();
        return fulfillmentService.confirmReceived(userId, orderNo);
    }

    @GetMapping("/{orderNo}/shipment")
    public FulfillmentDtos.ShipmentResponse getShipment(@PathVariable String orderNo) {
        AuthenticatedUser user = authContext.requireCurrentUser();
        return fulfillmentService.getShipment(user.userId(), user.role() == UserRole.ADMIN, orderNo);
    }
}
