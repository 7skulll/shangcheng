package com.shangcheng.mall.order.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;

import com.shangcheng.mall.order.port.CartCheckoutItem;

public final class OrderRequestHasher {

    private OrderRequestHasher() {
    }

    public static String hashItems(List<CartCheckoutItem> items) {
        String canonical = items.stream()
                .sorted(Comparator.comparingLong(CartCheckoutItem::skuId))
                .map(item -> item.skuId() + ":" + item.quantity() + ":" + item.cartVersion())
                .collect(Collectors.joining(","));
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
