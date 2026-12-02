package com.shangcheng.mall.catalog.web;

import java.util.List;

import com.shangcheng.mall.catalog.service.CatalogService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/products")
public class CatalogController {

    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping
    public List<CatalogDtos.ProductDetailResponse> listOnSaleProducts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return catalogService.listOnSaleProducts(page, size);
    }

    @GetMapping("/{productId}")
    public CatalogDtos.ProductDetailResponse getProductDetail(@PathVariable long productId) {
        return catalogService.getProductDetail(productId);
    }
}
