package com.shangcheng.mall.order.api;

import java.util.List;

import com.shangcheng.mall.inventory.api.SkuQuantity;

public record AftersaleRestockResult(
        String orderNo,
        String aftersaleNo,
        boolean restocked,
        List<SkuQuantity> items) {
}
