package com.shangcheng.mall.notification.channel;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class MockNotificationChannel implements NotificationChannel {

    public static final String CHANNEL_NAME = "MOCK_SMS";

    private static final Logger log = LoggerFactory.getLogger(MockNotificationChannel.class);

    public record DeliveryAttempt(NotificationRequest request, boolean transactionActive, boolean succeeded) {
    }

    private final List<DeliveryAttempt> attempts = new CopyOnWriteArrayList<>();
    private final Map<String, AtomicInteger> remainingFailuresByEvent = new ConcurrentHashMap<>();
    private final Map<String, String> alwaysFailEvents = new ConcurrentHashMap<>();

    @Override
    public String channelName() {
        return CHANNEL_NAME;
    }

    @Override
    public void send(NotificationRequest request) {
        boolean txActive = TransactionSynchronizationManager.isActualTransactionActive();
        String alwaysReason = alwaysFailEvents.get(request.eventId());
        if (alwaysReason != null) {
            attempts.add(new DeliveryAttempt(request, txActive, false));
            throw new IllegalStateException(alwaysReason);
        }
        AtomicInteger remaining = remainingFailuresByEvent.get(request.eventId());
        if (remaining != null && remaining.getAndUpdate(v -> v > 0 ? v - 1 : 0) > 0) {
            attempts.add(new DeliveryAttempt(request, txActive, false));
            throw new IllegalStateException("Injected transient notification failure for eventId=" + request.eventId());
        }
        attempts.add(new DeliveryAttempt(request, txActive, true));
        log.info("[MOCK_NOTIFICATION] channel={} requestNo={} eventType={} orderNo={} userId={}",
                request.channel(), request.requestNo(), request.eventType(), request.orderNo(), request.userId());
    }

    public void failNextAttemptsForEvent(String eventId, int failureCount) {
        remainingFailuresByEvent.put(eventId, new AtomicInteger(Math.max(0, failureCount)));
    }

    public void failAlwaysForEvent(String eventId, String reason) {
        alwaysFailEvents.put(eventId, reason == null ? "Injected persistent notification failure" : reason);
    }

    public void clearFaultsForEvent(String eventId) {
        remainingFailuresByEvent.remove(eventId);
        alwaysFailEvents.remove(eventId);
    }

    public List<DeliveryAttempt> getAttempts() {
        return List.copyOf(attempts);
    }

    public long countSuccessfulSendsForRequestNo(String requestNo) {
        return attempts.stream()
                .filter(a -> a.succeeded() && requestNo.equals(a.request().requestNo()))
                .count();
    }

    public void reset() {
        attempts.clear();
        remainingFailuresByEvent.clear();
        alwaysFailEvents.clear();
    }
}
