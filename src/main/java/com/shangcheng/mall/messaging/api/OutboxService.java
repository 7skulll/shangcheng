package com.shangcheng.mall.messaging.api;

public interface OutboxService {

    void saveInCurrentTransaction(OutboxCommand command);

    void saveBusinessEventInCurrentTransaction(BusinessOutboxCommand command);
}
