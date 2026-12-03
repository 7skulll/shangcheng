package com.shangcheng.mall.payment.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.payment.domain.RefundRecordEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface RefundRecordMapper extends BaseMapper<RefundRecordEntity> {

    @Select("SELECT * FROM refund_record WHERE aftersale_no = #{aftersaleNo}")
    RefundRecordEntity findByAftersaleNo(@Param("aftersaleNo") String aftersaleNo);

    @Select("SELECT * FROM refund_record WHERE aftersale_no = #{aftersaleNo} FOR UPDATE")
    RefundRecordEntity findByAftersaleNoForUpdate(@Param("aftersaleNo") String aftersaleNo);

    @Select("SELECT * FROM refund_record WHERE refund_no = #{refundNo}")
    RefundRecordEntity findByRefundNo(@Param("refundNo") String refundNo);

    @Select("""
            SELECT * FROM refund_record
            WHERE channel = #{channel} AND merchant_id = #{merchantId} AND channel_refund_no = #{channelRefundNo}
            """)
    RefundRecordEntity findByChannelRefundNo(@Param("channel") String channel,
                                             @Param("merchantId") String merchantId,
                                             @Param("channelRefundNo") String channelRefundNo);

    @Select("""
            SELECT * FROM refund_record
            WHERE channel = #{channel}
              AND merchant_id = #{merchantId}
              AND currency = #{currency}
              AND status = 'SUCCEEDED'
              AND refunded_at >= #{startInclusive}
              AND refunded_at < #{endExclusive}
            ORDER BY id ASC
            """)
    List<RefundRecordEntity> findSucceededByScopeAndRefundedAtRange(@Param("channel") String channel,
                                                                    @Param("merchantId") String merchantId,
                                                                    @Param("currency") String currency,
                                                                    @Param("startInclusive") LocalDateTime startInclusive,
                                                                    @Param("endExclusive") LocalDateTime endExclusive);
}
