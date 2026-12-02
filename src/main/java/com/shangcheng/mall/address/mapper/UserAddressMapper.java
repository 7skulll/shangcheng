package com.shangcheng.mall.address.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.address.domain.UserAddressEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserAddressMapper extends BaseMapper<UserAddressEntity> {

    @Select("SELECT id FROM mall_user WHERE id = #{userId} FOR UPDATE")
    Long lockAddressBookOwner(@Param("userId") long userId);

    @Select("SELECT * FROM user_address WHERE user_id = #{userId} ORDER BY default_flag DESC, id ASC")
    List<UserAddressEntity> findByUserId(@Param("userId") long userId);

    @Select("SELECT * FROM user_address WHERE id = #{addressId} AND user_id = #{userId}")
    UserAddressEntity findOwned(@Param("userId") long userId, @Param("addressId") long addressId);

    @Select("SELECT * FROM user_address WHERE user_id = #{userId} ORDER BY id ASC LIMIT 1")
    UserAddressEntity findFirstByUserId(@Param("userId") long userId);

    @Select("SELECT COUNT(*) FROM user_address WHERE user_id = #{userId}")
    int countByUser(@Param("userId") long userId);

    @Select("SELECT COUNT(*) FROM user_address WHERE user_id = #{userId} AND default_flag = 1")
    int countDefaultByUser(@Param("userId") long userId);

    @Update("""
            UPDATE user_address
            SET default_flag = 0,
                updated_at = #{now}
            WHERE user_id = #{userId}
              AND default_flag = 1
            """)
    int clearDefault(@Param("userId") long userId, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE user_address
            SET default_flag = 1,
                updated_at = #{now}
            WHERE id = #{addressId}
              AND user_id = #{userId}
            """)
    int markDefault(@Param("userId") long userId,
                    @Param("addressId") long addressId,
                    @Param("now") LocalDateTime now);
}
