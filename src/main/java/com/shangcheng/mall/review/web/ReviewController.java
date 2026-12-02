package com.shangcheng.mall.review.web;

import com.shangcheng.mall.review.service.ReviewService;
import com.shangcheng.mall.user.api.AuthContext;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReviewController {

    private final ReviewService reviewService;
    private final AuthContext authContext;

    public ReviewController(ReviewService reviewService, AuthContext authContext) {
        this.reviewService = reviewService;
        this.authContext = authContext;
    }

    @PostMapping("/api/v1/orders/{orderNo}/items/{orderItemId}/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    public ReviewDtos.ReviewResponse submit(@PathVariable String orderNo,
                                            @PathVariable long orderItemId,
                                            @Valid @RequestBody ReviewDtos.SubmitReviewRequest request) {
        long userId = authContext.requireCurrentUserId();
        return reviewService.submit(userId, orderNo, orderItemId, request.rating(), request.content());
    }

    @GetMapping("/api/v1/products/{productId}/reviews")
    public ReviewDtos.ProductReviewPage list(@PathVariable long productId,
                                             @RequestParam(defaultValue = "0") int offset,
                                             @RequestParam(defaultValue = "20") int limit) {
        return reviewService.listProductReviews(productId, offset, limit);
    }
}
