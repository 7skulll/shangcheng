package com.shangcheng.mall.fulfillment.port;

import java.time.Instant;

/**
 * 交易模块返回的履约状态推进结果。
 *
 * @param orderNo        订单号
 * @param orderStatus    推进后的订单状态（如 SHIPPED、COMPLETED）
 * @param outcome        APPLIED 表示本次调用完成了状态转换，ALREADY_APPLIED 表示此前已完成
 * @param transitionedAt 状态转换时间，重复调用返回原转换时间
 */
public record FulfillmentTransition(
        String orderNo,
        String orderStatus,
        FulfillmentOutcome outcome,
        Instant transitionedAt) {

    public boolean alreadyApplied() {
        return outcome == FulfillmentOutcome.ALREADY_APPLIED;
    }
}
