package com.shangcheng.mall.trade;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import com.shangcheng.mall.order.port.CartCheckoutItem;
import com.shangcheng.mall.order.port.CartCheckoutPort;
import com.shangcheng.mall.order.port.CartItemVersion;
import com.shangcheng.mall.order.port.CatalogSkuReader;
import com.shangcheng.mall.order.port.CurrentUserProvider;
import com.shangcheng.mall.order.port.OrderExpiryOutboxCommand;
import com.shangcheng.mall.order.port.OrderOutboxPort;
import com.shangcheng.mall.order.port.SkuCheckoutSnapshot;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@TestConfiguration
public class TradeTestDoubles {

    @Bean
    @Primary
    public ControllableClock controllableClock() {
        return new ControllableClock(Instant.parse("2026-12-02T06:00:00Z"));
    }

    @Bean
    @Primary
    public StubCatalogSkuReader stubCatalogSkuReader() {
        return new StubCatalogSkuReader();
    }

    @Bean
    @Primary
    public StubCartCheckoutPort stubCartCheckoutPort() {
        return new StubCartCheckoutPort();
    }

    @Bean
    @Primary
    public StubOrderOutboxPort stubOrderOutboxPort() {
        return new StubOrderOutboxPort();
    }

    @Bean
    @Primary
    public HeaderCurrentUserProvider headerCurrentUserProvider() {
        return new HeaderCurrentUserProvider();
    }

    public static class ControllableClock extends Clock {

        private final AtomicReference<Instant> current;
        private final ThreadLocal<Instant> threadOverride = new ThreadLocal<>();

        public ControllableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        public void setInstant(Instant instant) {
            current.set(instant);
        }

        public void advance(Duration duration) {
            current.updateAndGet(i -> i.plus(duration));
        }

        public void setThreadInstant(Instant instant) {
            threadOverride.set(instant);
        }

        public void clearThreadInstant() {
            threadOverride.remove();
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            Instant override = threadOverride.get();
            return override != null ? override : current.get();
        }
    }

    public static class StubCatalogSkuReader implements CatalogSkuReader {

        private final Map<Long, SkuCheckoutSnapshot> snapshots = new ConcurrentHashMap<>();

        public void put(SkuCheckoutSnapshot snapshot) {
            snapshots.put(snapshot.skuId(), snapshot);
        }

        public void reset() {
            snapshots.clear();
        }

        @Override
        public Map<Long, SkuCheckoutSnapshot> getSkuSnapshots(Collection<Long> skuIds) {
            Map<Long, SkuCheckoutSnapshot> result = new HashMap<>();
            for (Long skuId : skuIds) {
                SkuCheckoutSnapshot snapshot = snapshots.get(skuId);
                if (snapshot != null) {
                    result.put(skuId, snapshot);
                }
            }
            return result;
        }
    }

    public static class StubCartCheckoutPort implements CartCheckoutPort {

        private final Map<Long, List<CartCheckoutItem>> selectedByUser = new ConcurrentHashMap<>();
        private final List<ClearedCall> clearedCalls = new CopyOnWriteArrayList<>();
        private final AtomicReference<Runnable> beforeNextRead = new AtomicReference<>();

        public void beforeNextRead(Runnable action) {
            beforeNextRead.set(action);
        }

        public void setSelectedItems(long userId, List<CartCheckoutItem> items) {
            selectedByUser.put(userId, new CopyOnWriteArrayList<>(items));
        }

        public List<ClearedCall> getClearedCalls() {
            return List.copyOf(clearedCalls);
        }

        public void reset() {
            selectedByUser.clear();
            clearedCalls.clear();
            beforeNextRead.set(null);
        }

        @Override
        public List<CartCheckoutItem> getSelectedItems(long userId) {
            Runnable action = beforeNextRead.getAndSet(null);
            if (action != null) {
                action.run();
            }
            return selectedByUser.getOrDefault(userId, Collections.emptyList());
        }

        @Override
        public void clearCheckedOutItems(long userId, List<CartItemVersion> items) {
            clearedCalls.add(new ClearedCall(userId, List.copyOf(items)));
            selectedByUser.computeIfPresent(userId, (uid, existing) -> {
                existing.removeIf(cartItem -> items.stream().anyMatch(
                        v -> v.skuId() == cartItem.skuId() && v.cartVersion() == cartItem.cartVersion()));
                return existing;
            });
        }

        public record ClearedCall(long userId, List<CartItemVersion> items) {
        }
    }

    public static class StubOrderOutboxPort implements OrderOutboxPort {

        private final List<OrderExpiryOutboxCommand> saved = new CopyOnWriteArrayList<>();
        private final AtomicReference<RuntimeException> failureToThrow = new AtomicReference<>();

        public void failNextWith(RuntimeException exception) {
            failureToThrow.set(exception);
        }

        public List<OrderExpiryOutboxCommand> getSaved() {
            return List.copyOf(saved);
        }

        public void reset() {
            saved.clear();
            failureToThrow.set(null);
        }

        @Override
        public void saveOrderExpiryRequested(OrderExpiryOutboxCommand command) {
            RuntimeException failure = failureToThrow.getAndSet(null);
            if (failure != null) {
                throw failure;
            }
            saved.add(command);
        }
    }

    public static class HeaderCurrentUserProvider implements CurrentUserProvider {

        public static final String USER_ID_HEADER = "X-Test-User-Id";
        private final ThreadLocal<Long> fallbackUserId = new ThreadLocal<>();

        public void setFallbackUserId(Long userId) {
            if (userId == null) {
                fallbackUserId.remove();
            } else {
                fallbackUserId.set(userId);
            }
        }

        @Override
        public long requireCurrentUserId() {
            ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                HttpServletRequest request = attrs.getRequest();
                String header = request.getHeader(USER_ID_HEADER);
                if (header != null && !header.isBlank()) {
                    return Long.parseLong(header);
                }
            }
            Long fallback = fallbackUserId.get();
            if (fallback != null) {
                return fallback;
            }
            throw new IllegalStateException("No authenticated user in test context");
        }
    }
}
