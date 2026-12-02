package com.shangcheng.mall.aftersale.port;

import com.shangcheng.mall.aftersale.domain.AftersaleType;

/**
 * 售后服务对交易模块的依赖。实现由交易模块提供，SC-010 通过适配器接入
 * {@code OrderAftersaleTradeService}。
 *
 * <p>所有方法必须参与调用方事务：失败时抛 {@link com.shangcheng.mall.aftersale.domain.AftersaleException}，
 * 由调用方事务回滚工单写入。</p>
 */
public interface TradeAftersalePort {

    /** 读取可售后订单快照，校验订单归属。 */
    AftersaleOrderView loadOrder(long userId, String orderNo);

    /** 按售后单号占位订单，同一订单只允许一个有效占位。 */
    AftersaleHold hold(long userId, String orderNo, String aftersaleNo, AftersaleType type);

    /** 拒绝或关闭时释放占位。 */
    AftersaleRelease release(String orderNo, String aftersaleNo);

    /** 退货验收时按订单明细回补可用库存，重复调用不重复入库。 */
    AftersaleRestock restockForReturnAcceptance(String orderNo, String aftersaleNo);

    /** 执行模拟退款。失败时返回 succeeded=false 并保留待退款状态。 */
    RefundOutcome executeMockRefund(String orderNo, String aftersaleNo,
                                    boolean simulateFailure, String failureReason);
}
