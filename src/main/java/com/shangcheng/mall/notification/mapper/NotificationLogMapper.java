package com.shangcheng.mall.notification.mapper;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.notification.domain.NotificationLogEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface NotificationLogMapper extends BaseMapper<NotificationLogEntity> {

    @Insert("""
            INSERT IGNORE INTO notification_log
            (request_no, event_id, event_type, order_no, user_id, channel, status, attempt_count, payload, created_at, updated_at)
            VALUES (#{requestNo}, #{eventId}, #{eventType}, #{orderNo}, #{userId}, #{channel}, 'PENDING', 0, #{payload}, #{now}, #{now})
            """)
    int insertPendingIfAbsent(@Param("requestNo") String requestNo,
                              @Param("eventId") String eventId,
                              @Param("eventType") String eventType,
                              @Param("orderNo") String orderNo,
                              @Param("userId") long userId,
                              @Param("channel") String channel,
                              @Param("payload") String payload,
                              @Param("now") LocalDateTime now);

    @Select("""
            SELECT * FROM notification_log
            WHERE event_id = #{eventId} AND channel = #{channel}
            """)
    NotificationLogEntity findByEventIdAndChannel(@Param("eventId") String eventId,
                                                  @Param("channel") String channel);

    @Select("SELECT * FROM notification_log WHERE request_no = #{requestNo}")
    NotificationLogEntity findByRequestNo(@Param("requestNo") String requestNo);

    @Update("""
            UPDATE notification_log
            SET status = 'SUCCEEDED',
                attempt_count = attempt_count + 1,
                last_error = NULL,
                sent_at = #{sentAt},
                updated_at = #{updatedAt}
            WHERE request_no = #{requestNo} AND status <> 'SUCCEEDED'
            """)
    int markSucceeded(@Param("requestNo") String requestNo,
                      @Param("sentAt") LocalDateTime sentAt,
                      @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE notification_log
            SET status = 'FAILED',
                attempt_count = attempt_count + 1,
                last_error = #{lastError},
                updated_at = #{updatedAt}
            WHERE request_no = #{requestNo} AND status <> 'SUCCEEDED'
            """)
    int markFailed(@Param("requestNo") String requestNo,
                   @Param("lastError") String lastError,
                   @Param("updatedAt") LocalDateTime updatedAt);
}
