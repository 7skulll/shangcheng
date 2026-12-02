package com.shangcheng.mall.review.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.shangcheng.mall.review.domain.OrderItemReviewEntity;
import com.shangcheng.mall.review.domain.ReviewException;
import com.shangcheng.mall.review.mapper.OrderItemReviewMapper;
import com.shangcheng.mall.review.mapper.ProductReviewRow;
import com.shangcheng.mall.review.port.OrderReviewPort;
import com.shangcheng.mall.review.port.ReviewableItem;
import com.shangcheng.mall.review.port.ReviewableOrder;
import com.shangcheng.mall.review.web.ReviewDtos;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReviewService {

    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final int MAX_PAGE_SIZE = 50;

    private final OrderItemReviewMapper reviewMapper;
    private final OrderReviewPort orderReviewPort;
    private final Clock clock;

    public ReviewService(OrderItemReviewMapper reviewMapper,
                         OrderReviewPort orderReviewPort,
                         Clock clock) {
        this.reviewMapper = reviewMapper;
        this.orderReviewPort = orderReviewPort;
        this.clock = clock;
    }

    /**
     * 买家按本人已收货订单明细提交评价，唯一键 {@code uk_order_item_review_item} 保证每条明细只有一条评价。
     */
    @Transactional
    public ReviewDtos.ReviewResponse submit(long userId, String orderNo, long orderItemId,
                                            int rating, String content) {
        ReviewableOrder order = orderReviewPort.loadOrder(userId, orderNo);
        if (!STATUS_COMPLETED.equals(order.orderStatus())) {
            throw ReviewException.conflict("ORDER_NOT_COMPLETED",
                    "Reviews require a completed order, actual status " + order.orderStatus()
                            + ": " + orderNo);
        }
        ReviewableItem item = order.items().stream()
                .filter(candidate -> candidate.orderItemId() == orderItemId)
                .findFirst()
                .orElseThrow(() -> ReviewException.notFound("ORDER_ITEM_NOT_FOUND",
                        "Order item not found in order " + orderNo + ": " + orderItemId));

        LocalDateTime now = LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MILLIS),
                ZoneOffset.UTC);
        OrderItemReviewEntity entity = new OrderItemReviewEntity();
        entity.setOrderItemId(item.orderItemId());
        entity.setOrderNo(orderNo);
        entity.setUserId(userId);
        entity.setSkuId(item.skuId());
        entity.setRating(rating);
        entity.setContent(trimToNull(content));
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        try {
            reviewMapper.insert(entity);
        } catch (DuplicateKeyException ex) {
            throw ReviewException.conflict("REVIEW_ALREADY_SUBMITTED",
                    "Order item already reviewed: " + orderItemId);
        }
        return new ReviewDtos.ReviewResponse(entity.getId(), entity.getSkuId(), rating,
                entity.getContent(), toInstant(entity.getCreatedAt()));
    }

    @Transactional(readOnly = true)
    public ReviewDtos.ProductReviewPage listProductReviews(long productId, int offset, int limit) {
        int safeOffset = Math.max(offset, 0);
        int safeLimit = limit <= 0 ? 20 : Math.min(limit, MAX_PAGE_SIZE);
        List<ReviewDtos.ProductReviewResponse> items = reviewMapper
                .findByProductId(productId, safeOffset, safeLimit)
                .stream()
                .map(ReviewService::toResponse)
                .toList();
        return new ReviewDtos.ProductReviewPage(items, safeOffset, safeLimit);
    }

    private static ReviewDtos.ProductReviewResponse toResponse(ProductReviewRow row) {
        return new ReviewDtos.ProductReviewResponse(
                row.getReviewId(),
                row.getSkuId(),
                row.getSkuName(),
                row.getRating(),
                row.getContent(),
                toInstant(row.getCreatedAt()));
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
