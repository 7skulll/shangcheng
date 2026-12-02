package com.shangcheng.mall.review.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.review.domain.OrderItemReviewEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface OrderItemReviewMapper extends BaseMapper<OrderItemReviewEntity> {

    @Select("""
            SELECT r.id AS review_id,
                   r.sku_id AS sku_id,
                   s.sku_name AS sku_name,
                   r.rating AS rating,
                   r.content AS content,
                   r.created_at AS created_at
            FROM order_item_review r
            JOIN product_sku s ON s.id = r.sku_id
            WHERE s.product_id = #{productId}
            ORDER BY r.created_at DESC, r.id DESC
            LIMIT #{limit} OFFSET #{offset}
            """)
    List<ProductReviewRow> findByProductId(@Param("productId") long productId,
                                           @Param("offset") int offset,
                                           @Param("limit") int limit);
}
