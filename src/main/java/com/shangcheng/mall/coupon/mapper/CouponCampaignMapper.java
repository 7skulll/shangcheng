package com.shangcheng.mall.coupon.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.coupon.domain.CouponCampaignEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CouponCampaignMapper extends BaseMapper<CouponCampaignEntity> {

    @Select("""
            SELECT * FROM coupon_campaign
            WHERE status = 'ACTIVE'
              AND claim_start_at <= #{now}
              AND claim_end_at >= #{now}
              AND valid_until > #{now}
            ORDER BY id DESC
            """)
    List<CouponCampaignEntity> findActiveCampaigns(@Param("now") LocalDateTime now);

    @Update("""
            UPDATE coupon_campaign
            SET remaining_count = remaining_count - 1,
                updated_at = #{now}
            WHERE id = #{campaignId}
              AND status = 'ACTIVE'
              AND remaining_count > 0
              AND claim_start_at <= #{now}
              AND claim_end_at >= #{now}
              AND valid_until > #{now}
            """)
    int decrementRemainingIfClaimable(@Param("campaignId") long campaignId,
                                      @Param("now") LocalDateTime now);
}
