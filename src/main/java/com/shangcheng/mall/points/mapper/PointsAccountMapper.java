package com.shangcheng.mall.points.mapper;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.points.domain.PointsAccountEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface PointsAccountMapper extends BaseMapper<PointsAccountEntity> {

    @Insert("""
            INSERT INTO points_account
            (user_id, balance, total_earned, total_deducted, created_at, updated_at)
            VALUES (#{userId}, 0, 0, 0, #{now}, #{now})
            ON DUPLICATE KEY UPDATE user_id = user_id
            """)
    int ensureAccount(@Param("userId") long userId, @Param("now") LocalDateTime now);

    @Select("SELECT * FROM points_account WHERE user_id = #{userId}")
    PointsAccountEntity findByUserId(@Param("userId") long userId);

    @Select("SELECT * FROM points_account WHERE user_id = #{userId} FOR UPDATE")
    PointsAccountEntity findByUserIdForUpdate(@Param("userId") long userId);

    @Update("""
            UPDATE points_account
            SET balance = balance + #{points},
                total_earned = total_earned + #{points},
                updated_at = #{updatedAt}
            WHERE user_id = #{userId}
            """)
    int credit(@Param("userId") long userId,
               @Param("points") long points,
               @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE points_account
            SET balance = balance - #{points},
                total_deducted = total_deducted + #{points},
                updated_at = #{updatedAt}
            WHERE user_id = #{userId} AND balance >= #{points}
            """)
    int deductIfSufficient(@Param("userId") long userId,
                           @Param("points") long points,
                           @Param("updatedAt") LocalDateTime updatedAt);
}
