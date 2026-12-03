package com.shangcheng.mall.payment.mapper;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.payment.domain.PaymentCallbackEventEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PaymentCallbackEventMapper extends BaseMapper<PaymentCallbackEventEntity> {

    @Insert("""
            INSERT IGNORE INTO payment_callback_event
            (channel, merchant_id, callback_event_id, biz_type, biz_no, channel_trade_no, status, processed_at)
            VALUES (#{channel}, #{merchantId}, #{callbackEventId}, #{bizType}, #{bizNo}, #{channelTradeNo}, #{status}, #{processedAt})
            """)
    int insertIgnore(@Param("channel") String channel,
                     @Param("merchantId") String merchantId,
                     @Param("callbackEventId") String callbackEventId,
                     @Param("bizType") String bizType,
                     @Param("bizNo") String bizNo,
                     @Param("channelTradeNo") String channelTradeNo,
                     @Param("status") String status,
                     @Param("processedAt") LocalDateTime processedAt);

    @Select("""
            SELECT * FROM payment_callback_event
            WHERE channel = #{channel} AND merchant_id = #{merchantId} AND callback_event_id = #{callbackEventId}
            """)
    PaymentCallbackEventEntity findByChannelAndEventId(@Param("channel") String channel,
                                                       @Param("merchantId") String merchantId,
                                                       @Param("callbackEventId") String callbackEventId);
}
