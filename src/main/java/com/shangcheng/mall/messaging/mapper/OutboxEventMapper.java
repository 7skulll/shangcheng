package com.shangcheng.mall.messaging.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.messaging.domain.OutboxEventEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OutboxEventMapper extends BaseMapper<OutboxEventEntity> {

    @Select("""
            SELECT * FROM outbox_event
            WHERE status = 'PENDING' AND next_retry_at <= #{now}
            ORDER BY next_retry_at ASC, id ASC
            LIMIT #{limit}
            """)
    List<OutboxEventEntity> findPendingBatch(@Param("now") LocalDateTime now, @Param("limit") int limit);

    @Select("SELECT * FROM outbox_event WHERE event_id = #{eventId}")
    OutboxEventEntity findByEventId(@Param("eventId") String eventId);

    @Update("""
            UPDATE outbox_event
            SET status = 'SENT', sent_at = #{sentAt}, last_error = NULL, updated_at = #{updatedAt}
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int markSent(@Param("id") long id,
                 @Param("sentAt") LocalDateTime sentAt,
                 @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE outbox_event
            SET retry_count = retry_count + 1,
                next_retry_at = #{nextRetryAt},
                last_error = #{lastError},
                updated_at = #{updatedAt}
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int markRetry(@Param("id") long id,
                  @Param("nextRetryAt") LocalDateTime nextRetryAt,
                  @Param("lastError") String lastError,
                  @Param("updatedAt") LocalDateTime updatedAt);
}
