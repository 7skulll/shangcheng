package com.shangcheng.mall.order.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.order.domain.TradeOrderItemEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface TradeOrderItemMapper extends BaseMapper<TradeOrderItemEntity> {

    @Select("SELECT * FROM trade_order_item WHERE order_no = #{orderNo} ORDER BY sku_id ASC")
    List<TradeOrderItemEntity> findByOrderNoOrderBySkuId(@Param("orderNo") String orderNo);
}
