package com.shangcheng.mall.payment.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.payment.domain.PaymentExceptionRecordEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PaymentExceptionRecordMapper extends BaseMapper<PaymentExceptionRecordEntity> {

    @Select("SELECT * FROM payment_exception_record WHERE order_no = #{orderNo} ORDER BY id DESC")
    List<PaymentExceptionRecordEntity> findByOrderNo(@Param("orderNo") String orderNo);

    @Select("SELECT * FROM payment_exception_record WHERE status = #{status} ORDER BY id DESC LIMIT #{limit}")
    List<PaymentExceptionRecordEntity> findByStatus(@Param("status") String status, @Param("limit") int limit);
}
