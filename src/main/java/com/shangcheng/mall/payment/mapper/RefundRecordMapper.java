package com.shangcheng.mall.payment.mapper;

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
}
