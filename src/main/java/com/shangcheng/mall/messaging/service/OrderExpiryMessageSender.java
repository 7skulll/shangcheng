package com.shangcheng.mall.messaging.service;

import com.shangcheng.mall.messaging.domain.OutboxEventEntity;

public interface OrderExpiryMessageSender {

    void send(OutboxEventEntity event) throws Exception;
}
