package com.shangcheng.mall.coupon.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.coupon.domain.UserCouponEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserCouponMapper extends BaseMapper<UserCouponEntity> {

    @Select("SELECT * FROM user_coupon WHERE user_id = #{userId} ORDER BY id DESC")
    List<UserCouponEntity> findByUserIdOrderByIdDesc(@Param("userId") long userId);

    @Select("SELECT * FROM user_coupon WHERE campaign_id = #{campaignId} AND user_id = #{userId}")
    UserCouponEntity findByCampaignIdAndUserId(@Param("campaignId") long campaignId,
                                               @Param("userId") long userId);

    @Update("""
            UPDATE user_coupon
            SET status = 'LOCKED',
                locked_order_no = #{orderNo},
                locked_at = #{now},
                updated_at = #{now}
            WHERE id = #{couponId}
              AND user_id = #{userId}
              AND status = 'AVAILABLE'
              AND valid_from <= #{now}
              AND valid_until > #{now}
            """)
    int lockIfAvailable(@Param("couponId") long couponId,
                        @Param("userId") long userId,
                        @Param("orderNo") String orderNo,
                        @Param("now") LocalDateTime now);

    @Update("""
            UPDATE user_coupon
            SET status = 'USED',
                used_at = #{now},
                updated_at = #{now}
            WHERE locked_order_no = #{orderNo}
              AND status = 'LOCKED'
            """)
    int markUsedIfLockedByOrder(@Param("orderNo") String orderNo,
                                @Param("now") LocalDateTime now);

    @Update("""
            UPDATE user_coupon
            SET status = CASE WHEN valid_until > #{now} THEN 'AVAILABLE' ELSE 'EXPIRED' END,
                locked_order_no = NULL,
                locked_at = NULL,
                updated_at = #{now}
            WHERE locked_order_no = #{orderNo}
              AND status = 'LOCKED'
            """)
    int releaseIfLockedByOrder(@Param("orderNo") String orderNo,
                               @Param("now") LocalDateTime now);
}
