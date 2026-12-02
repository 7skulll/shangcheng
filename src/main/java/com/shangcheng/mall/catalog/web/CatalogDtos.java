package com.shangcheng.mall.catalog.web;

import java.util.List;

import com.shangcheng.mall.catalog.domain.ProductStatus;
import com.shangcheng.mall.catalog.domain.SkuStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

public final class CatalogDtos {

    private CatalogDtos() {
    }

    public record CreateProductRequest(
            @NotBlank String name,
            String description,
            @NotEmpty @Valid List<CreateSkuRequest> skus) {
    }

    public record CreateSkuRequest(
            @NotBlank String skuCode,
            @NotBlank String skuName,
            @NotNull @Min(0) Long priceFen) {
    }

    public record UpdateProductRequest(
            @NotBlank String name,
            String description,
            @Valid List<UpdateSkuRequest> skus) {
    }

    public record UpdateSkuRequest(
            @NotNull Long skuId,
            @NotBlank String skuName,
            @NotNull @Min(0) Long priceFen,
            @NotNull SkuStatus status) {
    }

    public record SkuResponse(
            long skuId,
            String skuCode,
            String skuName,
            long priceFen,
            SkuStatus status) {
    }

    public record ProductDetailResponse(
            long productId,
            String name,
            String description,
            ProductStatus status,
            List<SkuResponse> skus) {
    }
}
