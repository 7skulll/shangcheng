package com.shangcheng.mall.fulfillment.port;

import java.util.Optional;

/**
 * 履约模块对本模块外部交易能力的依赖。业务实现由交易模块提供，SC-007 通过适配器接入
 * {@code com.shangcheng.mall.order.api.OrderFulfillmentService}。
 *
 * <p>实现必须参与调用方事务：状态推进失败时抛出 {@link com.shangcheng.mall.fulfillment.domain.FulfillmentException}，
 * 由调用方事务回滚本次发货记录写入。</p>
 */
public interface OrderFulfillmentPort {

    /** 仅允许带地址快照的 PAID → SHIPPED。重复调用返回 ALREADY_APPLIED。 */
    FulfillmentTransition markShipped(String orderNo);

    /** 仅允许本人已发货订单 SHIPPED → COMPLETED。重复确认返回 ALREADY_APPLIED。 */
    FulfillmentTransition confirmReceived(long userId, String orderNo);

    /** 物流查看前的归属核对。订单不存在时返回空。 */
    Optional<Long> findOrderOwnerId(String orderNo);
}
