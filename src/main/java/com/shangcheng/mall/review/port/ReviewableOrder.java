package com.shangcheng.mall.review.port;

import java.util.List;

public record ReviewableOrder(String orderNo, long userId, String orderStatus, List<ReviewableItem> items) {
}
