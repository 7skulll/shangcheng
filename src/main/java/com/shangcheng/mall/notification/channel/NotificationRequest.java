package com.shangcheng.mall.notification.channel;

public record NotificationRequest(
        String requestNo,
        String eventId,
        String eventType,
        String orderNo,
        long userId,
        String channel,
        String payload) {
}
