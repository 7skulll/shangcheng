package com.shangcheng.mall.aftersale.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.aftersale.domain.ReturnShipmentEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReturnShipmentMapper extends BaseMapper<ReturnShipmentEntity> {

    @Select("SELECT * FROM aftersale_return_shipment WHERE aftersale_no = #{aftersaleNo}")
    ReturnShipmentEntity findByAftersaleNo(@Param("aftersaleNo") String aftersaleNo);

    /** 唯一键冲突后读取胜出的记录，锁定读绕过当前事务快照。 */
    @Select("SELECT * FROM aftersale_return_shipment WHERE aftersale_no = #{aftersaleNo} FOR SHARE")
    ReturnShipmentEntity findByAftersaleNoForShare(@Param("aftersaleNo") String aftersaleNo);
}
