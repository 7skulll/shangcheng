package com.shangcheng.mall.audit.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.audit.domain.AdminAuditLogEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AdminAuditLogMapper extends BaseMapper<AdminAuditLogEntity> {

    @Select("""
            <script>
            SELECT * FROM admin_audit_log
            <where>
                <if test="actorUserId != null">AND actor_user_id = #{actorUserId}</if>
                <if test="outcome != null and outcome != ''">AND outcome = #{outcome}</if>
                <if test="pathPrefix != null and pathPrefix != ''">
                    AND request_path LIKE CONCAT(#{pathPrefix}, '%')
                </if>
                <if test="from != null">AND created_at &gt;= #{from}</if>
                <if test="to != null">AND created_at &lt; #{to}</if>
            </where>
            ORDER BY id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<AdminAuditLogEntity> search(@Param("actorUserId") Long actorUserId,
                                     @Param("outcome") String outcome,
                                     @Param("pathPrefix") String pathPrefix,
                                     @Param("from") LocalDateTime from,
                                     @Param("to") LocalDateTime to,
                                     @Param("offset") int offset,
                                     @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM admin_audit_log
            <where>
                <if test="actorUserId != null">AND actor_user_id = #{actorUserId}</if>
                <if test="outcome != null and outcome != ''">AND outcome = #{outcome}</if>
                <if test="pathPrefix != null and pathPrefix != ''">
                    AND request_path LIKE CONCAT(#{pathPrefix}, '%')
                </if>
                <if test="from != null">AND created_at &gt;= #{from}</if>
                <if test="to != null">AND created_at &lt; #{to}</if>
            </where>
            </script>
            """)
    long count(@Param("actorUserId") Long actorUserId,
               @Param("outcome") String outcome,
               @Param("pathPrefix") String pathPrefix,
               @Param("from") LocalDateTime from,
               @Param("to") LocalDateTime to);
}
