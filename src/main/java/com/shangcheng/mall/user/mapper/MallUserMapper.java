package com.shangcheng.mall.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.user.domain.MallUserEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface MallUserMapper extends BaseMapper<MallUserEntity> {

    @Select("SELECT * FROM mall_user WHERE username = #{username}")
    MallUserEntity findByUsername(@Param("username") String username);
}
