package com.shangcheng.mall.cart.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import com.shangcheng.mall.cart.api.CartCheckoutService;
import com.shangcheng.mall.cart.api.CartItemSnapshot;
import com.shangcheng.mall.cart.api.CartItemVersion;
import com.shangcheng.mall.cart.config.CartProperties;
import com.shangcheng.mall.cart.domain.CartException;
import com.shangcheng.mall.cart.web.CartDtos;
import com.shangcheng.mall.catalog.api.CatalogQueryService;
import com.shangcheng.mall.catalog.api.CatalogSkuSnapshot;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

@Service
@EnableConfigurationProperties(CartProperties.class)
public class RedisCartService implements CartCheckoutService {

    private static final String VERSION_FIELD = "_version";
    private static final String NEXT_VERSION_LUA = """
            local function nextVersion(cart)
              if redis.call('HEXISTS', cart, '_version') == 0 then
                -- Seed above legacy per-item versions when opening an existing cart.
                local time = redis.call('TIME')
                redis.call('HSET', cart, '_version', time[1] .. '000000')
              end
              redis.call('HINCRBY', cart, '_version', 1)
              return redis.call('HGET', cart, '_version')
            end
            """;

    private static final DefaultRedisScript<String> ADD_ITEM_SCRIPT = new DefaultRedisScript<>(
            NEXT_VERSION_LUA + """
            local raw = redis.call('HGET', KEYS[1], ARGV[1])
            local delta = tonumber(ARGV[2])
            local qty = delta
            if raw then
              local q, v, s = string.match(raw, '^(%d+):(%d+):([01])$')
              if q and v then
                qty = tonumber(q) + delta
              end
            end
            if qty > 2147483647 then
              return 'QUANTITY_LIMIT'
            end
            local encoded = qty .. ':' .. nextVersion(KEYS[1]) .. ':1'
            redis.call('HSET', KEYS[1], ARGV[1], encoded)
            return encoded
            """,
            String.class);

    private static final DefaultRedisScript<String> UPDATE_ITEM_SCRIPT = new DefaultRedisScript<>(
            NEXT_VERSION_LUA + """
            local raw = redis.call('HGET', KEYS[1], ARGV[1])
            if not raw then
              return nil
            end
            local q, v, s = string.match(raw, '^(%d+):(%d+):([01])$')
            local newQty = tonumber(ARGV[2])
            if newQty <= 0 then
              redis.call('HDEL', KEYS[1], ARGV[1])
              return 'DELETED'
            end
            local newSel = ARGV[3]
            if newSel == '' then
              newSel = s or '1'
            end
            local encoded = newQty .. ':' .. nextVersion(KEYS[1]) .. ':' .. newSel
            redis.call('HSET', KEYS[1], ARGV[1], encoded)
            return encoded
            """,
            String.class);

    private static final DefaultRedisScript<Long> REMOVE_IF_VERSION_MATCHES_SCRIPT = new DefaultRedisScript<>(
            """
            local removed = 0
            for i = 1, #ARGV, 2 do
              local skuId = ARGV[i]
              local expectedVer = ARGV[i + 1]
              local raw = redis.call('HGET', KEYS[1], skuId)
              if raw then
                local q, v, s = string.match(raw, '^(%d+):(%d+):([01])$')
                if v == expectedVer then
                  removed = removed + redis.call('HDEL', KEYS[1], skuId)
                end
              end
            end
            return removed
            """,
            Long.class);

    private static final DefaultRedisScript<Long> CLEAR_CART_SCRIPT = new DefaultRedisScript<>(
            """
            for _, field in ipairs(redis.call('HKEYS', KEYS[1])) do
              if field ~= '_version' then
                redis.call('HDEL', KEYS[1], field)
              end
            end
            return 1
            """,
            Long.class);

    private final StringRedisTemplate redisTemplate;
    private final CatalogQueryService catalogQueryService;
    private final CartProperties properties;

    public RedisCartService(StringRedisTemplate redisTemplate,
                            CatalogQueryService catalogQueryService,
                            CartProperties properties) {
        this.redisTemplate = redisTemplate;
        this.catalogQueryService = catalogQueryService;
        this.properties = properties;
    }

    public CartItemSnapshot addItem(long userId, long skuId, int quantityDelta) {
        if (quantityDelta <= 0) {
            throw CartException.badRequest("quantity must be positive");
        }
        Map<Long, CatalogSkuSnapshot> snapshots = catalogQueryService.getSkuSnapshotsFromDb(List.of(skuId));
        if (!snapshots.containsKey(skuId)) {
            throw CartException.notFound("SKU not found: " + skuId);
        }
        String encoded = redisTemplate.execute(
                ADD_ITEM_SCRIPT,
                List.of(cartKey(userId)),
                String.valueOf(skuId),
                String.valueOf(quantityDelta));
        if ("QUANTITY_LIMIT".equals(encoded)) {
            throw CartException.badRequest("total quantity exceeds the maximum supported value");
        }
        return decode(skuId, encoded);
    }

    public CartItemSnapshot updateItem(long userId, long skuId, int quantity, Boolean selected) {
        if (quantity < 0) {
            throw CartException.badRequest("quantity must be non-negative");
        }
        String selArg = selected == null ? "" : (selected ? "1" : "0");
        String encoded = redisTemplate.execute(
                UPDATE_ITEM_SCRIPT,
                List.of(cartKey(userId)),
                String.valueOf(skuId),
                String.valueOf(quantity),
                selArg);
        if (encoded == null) {
            throw CartException.notFound("Cart item not found for skuId: " + skuId);
        }
        if ("DELETED".equals(encoded)) {
            return null;
        }
        return decode(skuId, encoded);
    }

    public void removeItem(long userId, long skuId) {
        redisTemplate.opsForHash().delete(cartKey(userId), String.valueOf(skuId));
    }

    public void clearCart(long userId) {
        redisTemplate.execute(CLEAR_CART_SCRIPT, List.of(cartKey(userId)));
    }

    public CartDtos.CartView getCartView(long userId) {
        List<CartItemSnapshot> allItems = listAllItems(userId);
        if (allItems.isEmpty()) {
            return new CartDtos.CartView(userId, List.of());
        }
        List<Long> skuIds = allItems.stream().map(CartItemSnapshot::skuId).toList();
        Map<Long, CatalogSkuSnapshot> catalogMap = catalogQueryService.getSkuSnapshotsFromDb(skuIds);
        List<CartDtos.CartItemView> views = new ArrayList<>(allItems.size());
        for (CartItemSnapshot item : allItems) {
            CatalogSkuSnapshot sku = catalogMap.get(item.skuId());
            views.add(new CartDtos.CartItemView(
                    item.skuId(),
                    item.quantity(),
                    item.version(),
                    item.selected(),
                    sku == null ? null : sku.productName(),
                    sku == null ? null : sku.skuName(),
                    sku == null ? null : sku.unitPriceFen(),
                    sku != null && sku.sellable()));
        }
        return new CartDtos.CartView(userId, views);
    }

    public List<CartItemSnapshot> listAllItems(long userId) {
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(cartKey(userId));
        if (entries.isEmpty()) {
            return List.of();
        }
        List<CartItemSnapshot> items = new ArrayList<>(entries.size());
        for (Map.Entry<Object, Object> entry : entries.entrySet()) {
            if (VERSION_FIELD.equals(entry.getKey())) {
                continue;
            }
            long skuId = Long.parseLong(entry.getKey().toString());
            items.add(decode(skuId, entry.getValue().toString()));
        }
        items.sort(Comparator.comparingLong(CartItemSnapshot::skuId));
        return items;
    }

    @Override
    public List<CartItemSnapshot> listSelectedItems(long userId) {
        return listAllItems(userId).stream()
                .filter(CartItemSnapshot::selected)
                .toList();
    }

    @Override
    public int removeMatchingVersionItems(long userId, Collection<CartItemVersion> items) {
        if (items == null || items.isEmpty()) {
            return 0;
        }
        Object[] args = new Object[items.size() * 2];
        int i = 0;
        for (CartItemVersion item : items) {
            args[i++] = String.valueOf(item.skuId());
            args[i++] = String.valueOf(item.version());
        }
        Long removed = redisTemplate.execute(
                REMOVE_IF_VERSION_MATCHES_SCRIPT,
                Collections.singletonList(cartKey(userId)),
                args);
        return removed == null ? 0 : removed.intValue();
    }

    public String cartKey(long userId) {
        return properties.getKeyPrefix() + userId;
    }

    private static CartItemSnapshot decode(long skuId, String encoded) {
        if (encoded == null) {
            throw new IllegalStateException("Unexpected null Redis cart payload for skuId=" + skuId);
        }
        String[] parts = encoded.split(":");
        if (parts.length != 3) {
            throw new IllegalStateException("Corrupted Redis cart payload for skuId=" + skuId + ": " + encoded);
        }
        int quantity = Integer.parseInt(parts[0]);
        long version = Long.parseLong(parts[1]);
        boolean selected = "1".equals(parts[2]);
        return new CartItemSnapshot(skuId, quantity, version, selected);
    }
}
