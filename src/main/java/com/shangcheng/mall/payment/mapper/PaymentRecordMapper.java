package com.shangcheng.mall.payment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.payment.domain.PaymentRecordEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PaymentRecordMapper extends BaseMapper<PaymentRecordEntity> {

    @Select("SELECT * FROM payment_record WHERE order_no = #{orderNo}")
    PaymentRecordEntity findByOrderNo(@Param("orderNo") String orderNo);
}
