package com.shangcheng.mall.messaging.api;

public interface TradeEventHandler {

    String consumerGroup();

    boolean supports(String eventType);

    void handle(String eventId, String eventType, String aggregateId, String payload) throws Exception;
}
