package com.shangcheng.mall.payment.service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import com.shangcheng.mall.payment.domain.PaymentExceptionRecordEntity;
import com.shangcheng.mall.payment.mapper.PaymentExceptionRecordMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentExceptionTxService {

    private final PaymentExceptionRecordMapper exceptionMapper;

    public PaymentExceptionTxService(PaymentExceptionRecordMapper exceptionMapper) {
        this.exceptionMapper = exceptionMapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PaymentExceptionRecordEntity recordException(String bizType,
                                                        String orderNo,
                                                        String bizNo,
                                                        String channel,
                                                        String merchantId,
                                                        String channelTradeNo,
                                                        String reasonCode,
                                                        String detail,
                                                        Instant nextVerifyAt) {
        LocalDateTime nowUtc = LocalDateTime.ofInstant(Instant.now().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
        PaymentExceptionRecordEntity entity = new PaymentExceptionRecordEntity();
        entity.setBizType(bizType);
        entity.setOrderNo(orderNo);
        entity.setBizNo(bizNo);
        entity.setChannel(channel);
        entity.setMerchantId(merchantId);
        entity.setChannelTradeNo(channelTradeNo);
        entity.setReasonCode(reasonCode);
        entity.setDetail(truncate(detail, 500));
        entity.setStatus("OPEN");
        entity.setNextVerifyAt(nextVerifyAt == null ? null
                : LocalDateTime.ofInstant(nextVerifyAt.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC));
        entity.setCreatedAt(nowUtc);
        entity.setUpdatedAt(nowUtc);
        exceptionMapper.insert(entity);
        return entity;
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }
}
