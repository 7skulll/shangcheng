package com.shangcheng.mall.notification.channel;

public interface NotificationChannel {

    String channelName();

    void send(NotificationRequest request);
}
