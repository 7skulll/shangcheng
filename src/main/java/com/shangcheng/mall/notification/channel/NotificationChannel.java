package com.shangcheng.mall.notification.channel;

public interface NotificationChannel {

    String channelName();

    /** Retries reuse the same request number, which the external provider uses for idempotency. */
    void send(NotificationRequest request);
}
