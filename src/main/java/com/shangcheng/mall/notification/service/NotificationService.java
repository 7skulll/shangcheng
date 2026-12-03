package com.shangcheng.mall.notification.service;

import com.shangcheng.mall.messaging.service.DeadLetterService;
import com.shangcheng.mall.notification.channel.NotificationChannel;
import com.shangcheng.mall.notification.channel.NotificationRequest;
import org.springframework.stereotype.Service;

@Service
public class NotificationService {

    private final NotificationLogTxService txService;
    private final NotificationChannel notificationChannel;

    public NotificationService(NotificationLogTxService txService,
                               NotificationChannel notificationChannel) {
        this.txService = txService;
        this.notificationChannel = notificationChannel;
    }

    public static String buildRequestNo(String channel, String eventId) {
        return "NTF:" + channel + ":" + eventId;
    }

    /**
     * Intentionally NOT @Transactional: external channel invocation MUST occur outside database transactions.
     */
    public boolean deliver(String consumerGroup,
                           String eventId,
                           String eventType,
                           String orderNo,
                           long userId,
                           String payload) {
        String channel = notificationChannel.channelName();
        String requestNo = buildRequestNo(channel, eventId);

        boolean shouldSend = txService.prepareDelivery(
                consumerGroup, requestNo, eventId, eventType, orderNo, userId, channel, payload);
        if (!shouldSend) {
            return false;
        }

        NotificationRequest request = new NotificationRequest(
                requestNo, eventId, eventType, orderNo, userId, channel, payload);
        try {
            notificationChannel.send(request);
            txService.markSucceeded(consumerGroup, requestNo, eventId, eventType, orderNo);
            return true;
        } catch (Exception ex) {
            txService.markFailed(requestNo, DeadLetterService.truncateError(ex));
            throw ex;
        }
    }
}
