package com.shangcheng.mall.inventory.web;

import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.inventory.api.InventorySnapshot;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.UserRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Profile({"dev", "test"})
@RestController
@RequestMapping("/api/v1/dev/inventory")
public class DevInventoryController {

    private final InventoryApplicationService inventoryService;

    private final AuthContext authContext;

    public DevInventoryController(InventoryApplicationService inventoryService, AuthContext authContext) {
        this.inventoryService = inventoryService;
        this.authContext = authContext;
    }

    @PostMapping("/{skuId}/init")
    public InventorySnapshot initInventory(@PathVariable long skuId,
                                           @Valid @RequestBody InitInventoryRequest request) {
        authContext.requireRole(UserRole.ADMIN);
        return inventoryService.initializeInventory(skuId, request.availableQty());
    }

    public record InitInventoryRequest(@NotNull @Min(0) Integer availableQty) {
    }
}
