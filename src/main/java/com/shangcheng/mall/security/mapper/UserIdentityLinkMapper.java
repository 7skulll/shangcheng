package com.shangcheng.mall.security.mapper;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface UserIdentityLinkMapper {

    @Select("SELECT user_id FROM user_identity_link WHERE issuer = #{issuer} AND external_subject = #{subject}")
    Long findUserId(@Param("issuer") String issuer, @Param("subject") String subject);

    @Insert("""
            INSERT INTO user_identity_link (issuer, external_subject, user_id, created_at)
            VALUES (#{issuer}, #{subject}, #{userId}, #{createdAt})
            """)
    int insert(@Param("issuer") String issuer,
               @Param("subject") String subject,
               @Param("userId") long userId,
               @Param("createdAt") LocalDateTime createdAt);
}
