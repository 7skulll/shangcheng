package com.shangcheng.mall.inventory.web;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import com.shangcheng.mall.inventory.api.InventoryApplicationService;
import com.shangcheng.mall.inventory.api.InventorySnapshot;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/inventory")
public class InventoryController {

    private static final int MAX_BATCH_SIZE = 100;

    private final InventoryApplicationService inventoryService;

    public InventoryController(InventoryApplicationService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping
    public List<InventorySnapshot> getInventories(@RequestParam List<Long> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return List.of();
        }
        List<InventorySnapshot> result = new ArrayList<>();
        int count = 0;
        for (Long skuId : new LinkedHashSet<>(skuIds)) {
            if (skuId == null || skuId <= 0) {
                continue;
            }
            if (++count > MAX_BATCH_SIZE) {
                break;
            }
            inventoryService.getInventory(skuId).ifPresent(result::add);
        }
        return result;
    }
}
