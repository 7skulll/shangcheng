package com.shangcheng.mall.points.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.points.domain.PointsLedgerEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PointsLedgerMapper extends BaseMapper<PointsLedgerEntity> {

    @Select("""
            SELECT * FROM points_ledger
            WHERE order_no = #{orderNo} AND change_type = #{changeType}
            LIMIT 1
            """)
    PointsLedgerEntity findByOrderNoAndChangeType(@Param("orderNo") String orderNo,
                                                  @Param("changeType") String changeType);

    @Select("""
            SELECT * FROM points_ledger
            WHERE user_id = #{userId}
            ORDER BY id DESC
            LIMIT #{limit} OFFSET #{offset}
            """)
    List<PointsLedgerEntity> findByUserId(@Param("userId") long userId,
                                          @Param("offset") int offset,
                                          @Param("limit") int limit);
}
