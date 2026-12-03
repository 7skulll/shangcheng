package com.shangcheng.mall.aftersale.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.aftersale.domain.AftersaleTicketEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AftersaleTicketMapper extends BaseMapper<AftersaleTicketEntity> {

    @Select("SELECT * FROM aftersale_ticket WHERE aftersale_no = #{aftersaleNo}")
    AftersaleTicketEntity findByAftersaleNo(@Param("aftersaleNo") String aftersaleNo);

    @Select("SELECT * FROM aftersale_ticket WHERE aftersale_no = #{aftersaleNo} FOR UPDATE")
    AftersaleTicketEntity findByAftersaleNoForUpdate(@Param("aftersaleNo") String aftersaleNo);

    @Select("""
            <script>
            SELECT * FROM aftersale_ticket
            WHERE user_id = #{userId}
            <if test="status != null">AND status = #{status}</if>
            ORDER BY id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<AftersaleTicketEntity> findByUserId(@Param("userId") long userId,
                                            @Param("status") String status,
                                            @Param("offset") int offset,
                                            @Param("limit") int limit);

    @Select("""
            <script>
            SELECT * FROM aftersale_ticket
            WHERE 1 = 1
            <if test="status != null">AND status = #{status}</if>
            ORDER BY id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<AftersaleTicketEntity> findForAdmin(@Param("status") String status,
                                             @Param("offset") int offset,
                                             @Param("limit") int limit);

    @Update("""
            UPDATE aftersale_ticket
            SET status = 'REFUND_PENDING',
                reviewed_by = #{reviewerId},
                reviewed_at = #{now},
                review_note = #{note},
                updated_at = #{now}
            WHERE id = #{id}
              AND status = 'REQUESTED'
            """)
    int approveToRefundPending(@Param("id") long id,
                               @Param("reviewerId") long reviewerId,
                               @Param("note") String note,
                               @Param("now") LocalDateTime now);

    @Update("""
            UPDATE aftersale_ticket
            SET status = 'RETURN_PENDING',
                reviewed_by = #{reviewerId},
                reviewed_at = #{now},
                review_note = #{note},
                updated_at = #{now}
            WHERE id = #{id}
              AND status = 'REQUESTED'
            """)
    int approveToReturnPending(@Param("id") long id,
                               @Param("reviewerId") long reviewerId,
                               @Param("note") String note,
                               @Param("now") LocalDateTime now);

    @Update("""
            UPDATE aftersale_ticket
            SET status = 'REJECTED',
                reviewed_by = #{reviewerId},
                reviewed_at = #{now},
                review_note = #{note},
                updated_at = #{now}
            WHERE id = #{id}
              AND status = 'REQUESTED'
            """)
    int reject(@Param("id") long id,
               @Param("reviewerId") long reviewerId,
               @Param("note") String note,
               @Param("now") LocalDateTime now);

    @Update("""
            UPDATE aftersale_ticket
            SET status = 'REFUND_PENDING',
                reviewed_by = #{reviewerId},
                reviewed_at = #{now},
                review_note = #{note},
                updated_at = #{now}
            WHERE id = #{id}
              AND status = 'RETURN_PENDING'
            """)
    int markAccepted(@Param("id") long id,
                     @Param("reviewerId") long reviewerId,
                     @Param("note") String note,
                     @Param("now") LocalDateTime now);

    @Update("""
            UPDATE aftersale_ticket
            SET status = 'REFUNDED',
                refund_no = #{refundNo},
                refunded_at = #{refundedAt},
                refund_failure_reason = NULL,
                updated_at = #{now}
            WHERE id = #{id}
              AND status = 'REFUND_PENDING'
            """)
    int markRefunded(@Param("id") long id,
                     @Param("refundNo") String refundNo,
                     @Param("refundedAt") LocalDateTime refundedAt,
                     @Param("now") LocalDateTime now);

    @Update("""
            UPDATE aftersale_ticket
            SET refund_no = #{refundNo},
                refund_failure_reason = #{failureReason},
                updated_at = #{now}
            WHERE id = #{id}
              AND status = 'REFUND_PENDING'
            """)
    int recordRefundFailure(@Param("id") long id,
                            @Param("refundNo") String refundNo,
                            @Param("failureReason") String failureReason,
                            @Param("now") LocalDateTime now);

    @Update("""
            UPDATE aftersale_ticket
            SET refund_amount = #{refundAmount},
                currency = #{currency},
                payment_no = #{paymentNo},
                updated_at = #{now}
            WHERE id = #{id}
            """)
    int updateHoldAmount(@Param("id") long id,
                         @Param("refundAmount") long refundAmount,
                         @Param("currency") String currency,
                         @Param("paymentNo") String paymentNo,
                         @Param("now") LocalDateTime now);
}
