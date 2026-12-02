package com.shangcheng.mall.fulfillment.mapper;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.fulfillment.domain.ShipmentEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ShipmentMapper extends BaseMapper<ShipmentEntity> {

    @Select("SELECT * FROM shipment WHERE order_no = #{orderNo}")
    ShipmentEntity findByOrderNo(@Param("orderNo") String orderNo);

    /**
     * 唯一键冲突后读取胜出的记录。锁定读绕过当前事务的快照，能看到刚提交的并发发货。
     */
    @Select("SELECT * FROM shipment WHERE order_no = #{orderNo} FOR SHARE")
    ShipmentEntity findByOrderNoForShare(@Param("orderNo") String orderNo);

    @Select("SELECT * FROM shipment WHERE order_no = #{orderNo} FOR UPDATE")
    ShipmentEntity findByOrderNoForUpdate(@Param("orderNo") String orderNo);

    @Update("""
            UPDATE shipment
            SET received_at = #{now},
                updated_at = #{now}
            WHERE order_no = #{orderNo}
              AND received_at IS NULL
            """)
    int markReceived(@Param("orderNo") String orderNo, @Param("now") LocalDateTime now);
}
