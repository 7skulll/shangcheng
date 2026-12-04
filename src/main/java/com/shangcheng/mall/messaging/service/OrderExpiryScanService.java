package com.shangcheng.mall.messaging.service;

import java.time.Instant;
import java.util.List;

import com.shangcheng.mall.messaging.api.ExpiredOrderSummary;
import com.shangcheng.mall.messaging.api.OrderExpiryGateway;
import com.shangcheng.mall.messaging.config.MessagingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class OrderExpiryScanService {

    private static final Logger log = LoggerFactory.getLogger(OrderExpiryScanService.class);

    private final OrderExpiryGateway orderExpiryGateway;
    private final MessagingProperties properties;

    public OrderExpiryScanService(OrderExpiryGateway orderExpiryGateway,
                                  MessagingProperties properties) {
        this.orderExpiryGateway = orderExpiryGateway;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${mall.messaging.scan-fixed-delay:PT10S}")
    public void scheduledScan() {
        if (!properties.isScanEnabled()) {
            return;
        }
        scanAndCloseExpiredOrders(Instant.now());
    }

    public int scanAndCloseExpiredOrders(Instant now) {
        int batchSize = Math.max(properties.getScanBatchSize(), 1);
        Instant afterExpireAt = null;
        String afterOrderNo = null;
        int processed = 0;

        while (true) {
            List<ExpiredOrderSummary> batch = orderExpiryGateway.findExpiredPendingOrders(
                    now, afterExpireAt, afterOrderNo, batchSize);
            if (batch == null || batch.isEmpty()) {
                break;
            }
            for (ExpiredOrderSummary order : batch) {
                try {
                    orderExpiryGateway.closeExpiredOrder(order.orderNo(), now);
                    processed++;
                } catch (RuntimeException ex) {
                    log.warn("Failed to close expired order orderNo={}", order.orderNo(), ex);
                }
            }
            if (batch.size() < batchSize) {
                break;
            }
            ExpiredOrderSummary last = batch.get(batch.size() - 1);
            afterExpireAt = last.expireAt();
            afterOrderNo = last.orderNo();
        }
        return processed;
    }
}
