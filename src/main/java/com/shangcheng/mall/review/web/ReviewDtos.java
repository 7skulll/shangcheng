package com.shangcheng.mall.review.web;

import java.time.Instant;
import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class ReviewDtos {

    private ReviewDtos() {
    }

    public record SubmitReviewRequest(
            @NotNull @Min(1) @Max(5) Integer rating,
            @Size(max = 500) String content) {
    }

    public record ReviewResponse(
            long reviewId,
            long skuId,
            int rating,
            String content,
            Instant createdAt) {
    }

    public record ProductReviewResponse(
            long reviewId,
            long skuId,
            String skuName,
            int rating,
            String content,
            Instant createdAt) {
    }

    public record ProductReviewPage(List<ProductReviewResponse> items, int offset, int limit) {
    }
}
