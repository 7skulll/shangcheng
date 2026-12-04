package com.shangcheng.mall.order.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface OrderCartConsumptionMapper {

    @Insert("""
            INSERT INTO order_cart_consumption (user_id, sku_id, cart_version)
            VALUES (#{userId}, #{skuId}, #{cartVersion})
            """)
    void insert(@Param("userId") long userId,
                @Param("skuId") long skuId,
                @Param("cartVersion") long cartVersion);
}
