package com.shangcheng.mall.review.mapper;

import java.time.LocalDateTime;

/**
 * 商品评价查询行，只包含公开展示字段，不含用户、订单与联系方式。
 */
public class ProductReviewRow {

    private Long reviewId;
    private Long skuId;
    private String skuName;
    private Integer rating;
    private String content;
    private LocalDateTime createdAt;

    public Long getReviewId() { return reviewId; }
    public void setReviewId(Long reviewId) { this.reviewId = reviewId; }

    public Long getSkuId() { return skuId; }
    public void setSkuId(Long skuId) { this.skuId = skuId; }

    public String getSkuName() { return skuName; }
    public void setSkuName(String skuName) { this.skuName = skuName; }

    public Integer getRating() { return rating; }
    public void setRating(Integer rating) { this.rating = rating; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
