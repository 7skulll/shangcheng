package com.shangcheng.mall.notification.service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import com.shangcheng.mall.messaging.mapper.MqConsumedEventMapper;
import com.shangcheng.mall.notification.domain.NotificationLogEntity;
import com.shangcheng.mall.notification.domain.NotificationStatus;
import com.shangcheng.mall.notification.mapper.NotificationLogMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationLogTxService {

    private final NotificationLogMapper logMapper;
    private final MqConsumedEventMapper consumedEventMapper;

    public NotificationLogTxService(NotificationLogMapper logMapper,
                                    MqConsumedEventMapper consumedEventMapper) {
        this.logMapper = logMapper;
        this.consumedEventMapper = consumedEventMapper;
    }

    /**
     * Ensures a notification_log row exists for (eventId, channel).
     * Returns true if delivery should proceed, false if already SUCCEEDED.
     */
    @Transactional
    public boolean prepareDelivery(String consumerGroup,
                                   String requestNo,
                                   String eventId,
                                   String eventType,
                                   String orderNo,
                                   long userId,
                                   String channel,
                                   String payload) {
        LocalDateTime nowUtc = utcNow();
        logMapper.insertPendingIfAbsent(requestNo, eventId, eventType, orderNo, userId, channel, payload, nowUtc);
        NotificationLogEntity existing = logMapper.findByEventIdAndChannel(eventId, channel);
        if (existing != null && NotificationStatus.SUCCEEDED.name().equals(existing.getStatus())) {
            consumedEventMapper.insertIgnore(consumerGroup, eventId, eventType, orderNo, nowUtc);
            return false;
        }
        return true;
    }

    @Transactional
    public void markSucceeded(String consumerGroup,
                              String requestNo,
                              String eventId,
                              String eventType,
                              String orderNo) {
        LocalDateTime nowUtc = utcNow();
        logMapper.markSucceeded(requestNo, nowUtc, nowUtc);
        consumedEventMapper.insertIgnore(consumerGroup, eventId, eventType, orderNo, nowUtc);
    }

    @Transactional
    public void markFailed(String requestNo, String error) {
        LocalDateTime nowUtc = utcNow();
        logMapper.markFailed(requestNo, error, nowUtc);
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(Instant.now().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }
}
