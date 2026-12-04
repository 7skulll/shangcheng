package com.shangcheng.mall.order.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface TradeOrderMapper extends BaseMapper<TradeOrderEntity> {

    @Select("SELECT * FROM trade_order WHERE order_no = #{orderNo}")
    TradeOrderEntity findByOrderNo(@Param("orderNo") String orderNo);

    @Select("SELECT * FROM trade_order WHERE order_no = #{orderNo} FOR UPDATE")
    TradeOrderEntity findByOrderNoForUpdate(@Param("orderNo") String orderNo);

    @Select("SELECT * FROM trade_order WHERE user_id = #{userId} AND idempotency_key = #{idempotencyKey}")
    TradeOrderEntity findByUserIdAndIdempotencyKey(@Param("userId") long userId,
                                                   @Param("idempotencyKey") String idempotencyKey);

    @Select("""
            <script>
            SELECT * FROM trade_order
            WHERE user_id = #{userId}
            <if test="status != null and status != ''">AND status = #{status}</if>
            ORDER BY id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<TradeOrderEntity> findByUserId(@Param("userId") long userId,
                                        @Param("status") String status,
                                        @Param("offset") int offset,
                                        @Param("limit") int limit);

    @Select("""
            <script>
            SELECT * FROM trade_order
            WHERE 1 = 1
            <if test="status != null and status != ''">AND status = #{status}</if>
            ORDER BY id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<TradeOrderEntity> findForAdmin(@Param("status") String status,
                                        @Param("offset") int offset,
                                        @Param("limit") int limit);

    @Update("""
            UPDATE trade_order
            SET status = 'PAID',
                paid_at = #{now},
                updated_at = #{now}
            WHERE order_no = #{orderNo}
              AND user_id = #{userId}
              AND status = 'PENDING_PAYMENT'
              AND expire_at > #{now}
            """)
    int markPaidIfPendingAndNotExpired(@Param("orderNo") String orderNo,
                                       @Param("userId") long userId,
                                       @Param("now") LocalDateTime now);

    @Update("""
            UPDATE trade_order
            SET status = 'PAID',
                paid_at = #{paidAt},
                updated_at = #{now}
            WHERE order_no = #{orderNo}
              AND status = 'PENDING_PAYMENT'
            """)
    int markPaidIfPending(@Param("orderNo") String orderNo,
                          @Param("paidAt") LocalDateTime paidAt,
                          @Param("now") LocalDateTime now);

    @Update("""
            UPDATE trade_order
            SET status = 'CLOSED',
                closed_at = #{now},
                close_reason = #{closeReason},
                updated_at = #{now}
            WHERE order_no = #{orderNo}
              AND status = 'PENDING_PAYMENT'
              AND expire_at <= #{now}
            """)
    int markClosedIfPendingAndExpired(@Param("orderNo") String orderNo,
                                      @Param("closeReason") String closeReason,
                                      @Param("now") LocalDateTime now);

    @Update("""
            UPDATE trade_order
            SET status = 'SHIPPED',
                shipped_at = #{now},
                updated_at = #{now}
            WHERE order_no = #{orderNo}
              AND status = 'PAID'
              AND active_aftersale_no IS NULL
              AND refund_status = 'NONE'
              AND receiver_name IS NOT NULL AND receiver_name <> ''
              AND receiver_phone IS NOT NULL AND receiver_phone <> ''
              AND receiver_address IS NOT NULL AND receiver_address <> ''
            """)
    int markShippedIfPaidWithAddress(@Param("orderNo") String orderNo,
                                     @Param("now") LocalDateTime now);

    @Update("""
            UPDATE trade_order
            SET active_aftersale_no = #{aftersaleNo},
                updated_at = #{now}
            WHERE order_no = #{orderNo}
              AND active_aftersale_no IS NULL
              AND refund_status = 'NONE'
            """)
    int reserveAftersaleHold(@Param("orderNo") String orderNo,
                             @Param("aftersaleNo") String aftersaleNo,
                             @Param("now") LocalDateTime now);

    @Update("""
            UPDATE trade_order
            SET active_aftersale_no = NULL,
                refund_status = 'NONE',
                updated_at = #{now}
            WHERE order_no = #{orderNo}
              AND active_aftersale_no = #{aftersaleNo}
              AND refund_status <> 'REFUNDED'
            """)
    int releaseAftersaleHold(@Param("orderNo") String orderNo,
                             @Param("aftersaleNo") String aftersaleNo,
                             @Param("now") LocalDateTime now);

    @Update("""
            UPDATE trade_order
            SET refund_status = 'REFUND_PENDING',
                updated_at = #{now}
            WHERE order_no = #{orderNo}
              AND active_aftersale_no = #{aftersaleNo}
              AND refund_status IN ('NONE', 'REFUND_PENDING')
            """)
    int markRefundPending(@Param("orderNo") String orderNo,
                          @Param("aftersaleNo") String aftersaleNo,
                          @Param("now") LocalDateTime now);

    @Update("""
            UPDATE trade_order
            SET active_aftersale_no = NULL,
                refund_status = 'REFUNDED',
                refunded_amount = #{refundedAmount},
                refunded_at = #{now},
                updated_at = #{now}
            WHERE order_no = #{orderNo}
              AND active_aftersale_no = #{aftersaleNo}
              AND refund_status <> 'REFUNDED'
            """)
    int markRefunded(@Param("orderNo") String orderNo,
                     @Param("aftersaleNo") String aftersaleNo,
                     @Param("refundedAmount") long refundedAmount,
                     @Param("now") LocalDateTime now);

    @Update("""
            UPDATE trade_order
            SET status = 'COMPLETED',
                completed_at = #{now},
                updated_at = #{now}
            WHERE order_no = #{orderNo}
              AND user_id = #{userId}
              AND status = 'SHIPPED'
            """)
    int markCompletedIfShipped(@Param("orderNo") String orderNo,
                               @Param("userId") long userId,
                               @Param("now") LocalDateTime now);

    @Select("""
            <script>
            SELECT order_no, expire_at
            FROM trade_order
            WHERE status = 'PENDING_PAYMENT'
              AND expire_at &lt;= #{asOf}
              <if test="afterExpireAt != null and afterOrderNo != null">
                AND (expire_at &gt; #{afterExpireAt}
                     OR (expire_at = #{afterExpireAt} AND order_no &gt; #{afterOrderNo}))
              </if>
            ORDER BY expire_at ASC, order_no ASC
            LIMIT #{limit}
            </script>
            """)
    List<TradeOrderEntity> findExpiredPendingOrders(@Param("asOf") LocalDateTime asOf,
                                                    @Param("afterExpireAt") LocalDateTime afterExpireAt,
                                                    @Param("afterOrderNo") String afterOrderNo,
                                                    @Param("limit") int limit);
}
