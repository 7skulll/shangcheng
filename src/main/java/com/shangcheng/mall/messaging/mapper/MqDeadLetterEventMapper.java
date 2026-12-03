package com.shangcheng.mall.messaging.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.messaging.domain.MqDeadLetterEventEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface MqDeadLetterEventMapper extends BaseMapper<MqDeadLetterEventEntity> {

    @Select("""
            SELECT * FROM mq_dead_letter_event
            WHERE consumer_group = #{consumerGroup} AND event_id = #{eventId}
            """)
    MqDeadLetterEventEntity findByGroupAndEventId(@Param("consumerGroup") String consumerGroup,
                                                  @Param("eventId") String eventId);

    @Select("""
            <script>
            SELECT * FROM mq_dead_letter_event
            <where>
                <if test="status != null and status != ''">
                    AND status = #{status}
                </if>
                <if test="consumerGroup != null and consumerGroup != ''">
                    AND consumer_group = #{consumerGroup}
                </if>
            </where>
            ORDER BY id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<MqDeadLetterEventEntity> findByFilter(@Param("status") String status,
                                               @Param("consumerGroup") String consumerGroup,
                                               @Param("offset") int offset,
                                               @Param("limit") int limit);

    @Update("""
            UPDATE mq_dead_letter_event
            SET status = 'REPLAYED',
                replay_count = replay_count + 1,
                replayed_at = #{replayedAt},
                last_error = NULL,
                updated_at = #{updatedAt}
            WHERE id = #{id}
            """)
    int markReplayed(@Param("id") long id,
                     @Param("replayedAt") LocalDateTime replayedAt,
                     @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE mq_dead_letter_event
            SET failure_count = failure_count + 1,
                last_error = #{lastError},
                status = 'OPEN',
                updated_at = #{updatedAt}
            WHERE id = #{id}
            """)
    int recordReplayFailure(@Param("id") long id,
                            @Param("lastError") String lastError,
                            @Param("updatedAt") LocalDateTime updatedAt);
}
