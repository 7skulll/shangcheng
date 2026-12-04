package com.shangcheng.mall.catalog.web;

import java.util.List;

import com.shangcheng.mall.catalog.domain.ProductStatus;
import com.shangcheng.mall.catalog.service.CatalogService;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.UserRole;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/products")
public class CatalogAdminController {

    private final CatalogService catalogService;
    private final AuthContext authContext;

    public CatalogAdminController(CatalogService catalogService, AuthContext authContext) {
        this.catalogService = catalogService;
        this.authContext = authContext;
    }

    @GetMapping
    public List<CatalogDtos.ProductDetailResponse> listProducts(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        authContext.requireRole(UserRole.ADMIN);
        return catalogService.listAdminProducts(status, page, size);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CatalogDtos.ProductDetailResponse createProduct(@Valid @RequestBody CatalogDtos.CreateProductRequest req) {
        authContext.requireRole(UserRole.ADMIN);
        return catalogService.createProduct(req);
    }

    @PutMapping("/{productId}")
    public CatalogDtos.ProductDetailResponse updateProduct(@PathVariable long productId,
                                                           @Valid @RequestBody CatalogDtos.UpdateProductRequest req) {
        authContext.requireRole(UserRole.ADMIN);
        return catalogService.updateProduct(productId, req);
    }

    @PostMapping("/{productId}/publish")
    public CatalogDtos.ProductDetailResponse publishProduct(@PathVariable long productId) {
        authContext.requireRole(UserRole.ADMIN);
        return catalogService.updateStatus(productId, ProductStatus.ON_SALE);
    }

    @PostMapping("/{productId}/unpublish")
    public CatalogDtos.ProductDetailResponse unpublishProduct(@PathVariable long productId) {
        authContext.requireRole(UserRole.ADMIN);
        return catalogService.updateStatus(productId, ProductStatus.OFF_SALE);
    }

    @GetMapping("/{productId}")
    public CatalogDtos.ProductDetailResponse getProduct(@PathVariable long productId) {
        authContext.requireRole(UserRole.ADMIN);
        return catalogService.getProductDetail(productId);
    }
}
