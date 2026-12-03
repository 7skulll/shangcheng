package com.shangcheng.mall.payment.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.payment.domain.PaymentRecordEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PaymentRecordMapper extends BaseMapper<PaymentRecordEntity> {

    @Select("SELECT * FROM payment_record WHERE order_no = #{orderNo}")
    PaymentRecordEntity findByOrderNo(@Param("orderNo") String orderNo);

    @Select("SELECT * FROM payment_record WHERE order_no = #{orderNo} FOR UPDATE")
    PaymentRecordEntity findByOrderNoForUpdate(@Param("orderNo") String orderNo);

    @Select("SELECT * FROM payment_record WHERE payment_no = #{paymentNo}")
    PaymentRecordEntity findByPaymentNo(@Param("paymentNo") String paymentNo);

    @Select("SELECT * FROM payment_record WHERE payment_no = #{paymentNo} FOR UPDATE")
    PaymentRecordEntity findByPaymentNoForUpdate(@Param("paymentNo") String paymentNo);

    @Select("""
            SELECT * FROM payment_record
            WHERE channel = #{channel} AND merchant_id = #{merchantId} AND channel_trade_no = #{channelTradeNo}
            """)
    PaymentRecordEntity findByChannelTradeNo(@Param("channel") String channel,
                                             @Param("merchantId") String merchantId,
                                             @Param("channelTradeNo") String channelTradeNo);

    @Select("""
            SELECT * FROM payment_record
            WHERE channel = #{channel}
              AND merchant_id = #{merchantId}
              AND currency = #{currency}
              AND status = 'SUCCEEDED'
              AND paid_at >= #{startInclusive}
              AND paid_at < #{endExclusive}
            ORDER BY id ASC
            """)
    List<PaymentRecordEntity> findSucceededByScopeAndPaidAtRange(@Param("channel") String channel,
                                                                 @Param("merchantId") String merchantId,
                                                                 @Param("currency") String currency,
                                                                 @Param("startInclusive") LocalDateTime startInclusive,
                                                                 @Param("endExclusive") LocalDateTime endExclusive);
}
