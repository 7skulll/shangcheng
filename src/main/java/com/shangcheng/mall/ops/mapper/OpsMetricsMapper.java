package com.shangcheng.mall.ops.mapper;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 只读运维指标查询，用于健康检查与告警阈值，不参与业务写入。 */
@Mapper
public interface OpsMetricsMapper {

    @Select("SELECT COUNT(*) FROM outbox_event WHERE status = 'PENDING'")
    long countPendingOutbox();

    @Select("SELECT COUNT(*) FROM outbox_event WHERE status = 'PENDING' AND retry_count > 0")
    long countRetryingOutbox();

    @Select("SELECT MIN(deliver_at) FROM outbox_event WHERE status = 'PENDING'")
    LocalDateTime oldestPendingDeliverAt();

    @Select("SELECT COUNT(*) FROM mq_dead_letter_event WHERE status = 'OPEN'")
    long countOpenDeadLetters();

    @Select("SELECT COUNT(*) FROM trade_order WHERE status = 'PENDING_PAYMENT'")
    long countPendingPaymentOrders();
}
