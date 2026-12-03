package com.shangcheng.mall.notification.service;

import com.shangcheng.mall.messaging.service.DeadLetterService;
import com.shangcheng.mall.notification.channel.NotificationChannel;
import com.shangcheng.mall.notification.channel.NotificationRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

    private final NotificationLogTxService txService;
    private final NotificationChannel notificationChannel;
    private final NotificationDeliveryLock deliveryLock;

    public NotificationService(NotificationLogTxService txService,
                               NotificationChannel notificationChannel,
                               NotificationDeliveryLock deliveryLock) {
        this.txService = txService;
        this.notificationChannel = notificationChannel;
        this.deliveryLock = deliveryLock;
    }

    public static String buildRequestNo(String channel, String eventId) {
        return "NTF:" + channel + ":" + eventId;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public boolean deliver(String consumerGroup,
                           String eventId,
                           String eventType,
                           String orderNo,
                           long userId,
                           String payload) {
        String channel = notificationChannel.channelName();
        String requestNo = buildRequestNo(channel, eventId);

        NotificationRequest request = new NotificationRequest(
                requestNo, eventId, eventType, orderNo, userId, channel, payload);
        return deliveryLock.withRequestLock(requestNo, () -> sendIfPending(consumerGroup, request));
    }

    private boolean sendIfPending(String consumerGroup, NotificationRequest request) {
        boolean shouldSend = txService.prepareDelivery(consumerGroup, request.requestNo(), request.eventId(),
                request.eventType(), request.orderNo(), request.userId(), request.channel(), request.payload());
        if (!shouldSend) {
            return false;
        }

        try {
            notificationChannel.send(request);
        } catch (RuntimeException ex) {
            txService.markFailed(request.requestNo(), DeadLetterService.truncateError(ex));
            throw ex;
        }
        txService.markSucceeded(consumerGroup, request.requestNo(), request.eventId(),
                request.eventType(), request.orderNo());
        return true;
    }
}
