package com.shangcheng.mall.messaging.mapper;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.messaging.domain.MqConsumedEventEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface MqConsumedEventMapper extends BaseMapper<MqConsumedEventEntity> {

    @Insert("""
            INSERT IGNORE INTO mq_consumed_event
            (consumer_group, event_id, event_type, aggregate_id, consumed_at)
            VALUES (#{consumerGroup}, #{eventId}, #{eventType}, #{aggregateId}, #{consumedAt})
            """)
    int insertIgnore(@Param("consumerGroup") String consumerGroup,
                     @Param("eventId") String eventId,
                     @Param("eventType") String eventType,
                     @Param("aggregateId") String aggregateId,
                     @Param("consumedAt") LocalDateTime consumedAt);

    @Select("""
            SELECT COUNT(*) FROM mq_consumed_event
            WHERE consumer_group = #{consumerGroup} AND event_id = #{eventId}
            """)
    int countByGroupAndEventId(@Param("consumerGroup") String consumerGroup,
                               @Param("eventId") String eventId);
}
