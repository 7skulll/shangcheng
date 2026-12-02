package com.shangcheng.mall.aftersale.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.aftersale.domain.ReturnAcceptanceEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReturnAcceptanceMapper extends BaseMapper<ReturnAcceptanceEntity> {

    @Select("SELECT * FROM aftersale_return_acceptance WHERE aftersale_no = #{aftersaleNo}")
    ReturnAcceptanceEntity findByAftersaleNo(@Param("aftersaleNo") String aftersaleNo);

    @Select("SELECT * FROM aftersale_return_acceptance WHERE aftersale_no = #{aftersaleNo} FOR SHARE")
    ReturnAcceptanceEntity findByAftersaleNoForShare(@Param("aftersaleNo") String aftersaleNo);
}
