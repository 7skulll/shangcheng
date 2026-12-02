package com.shangcheng.mall.review.port;

import java.util.List;

/**
 * 评价模块对交易模块的只读依赖：读取订单状态与明细，用于校验评价资格。
 */
public interface OrderReviewPort {

    ReviewableOrder loadOrder(long userId, String orderNo);
}
