package com.shangcheng.mall.catalog.service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.shangcheng.mall.catalog.api.CatalogQueryService;
import com.shangcheng.mall.catalog.api.CatalogSkuSnapshot;
import com.shangcheng.mall.catalog.domain.CatalogException;
import com.shangcheng.mall.catalog.domain.ProductEntity;
import com.shangcheng.mall.catalog.domain.ProductSkuEntity;
import com.shangcheng.mall.catalog.domain.ProductStatus;
import com.shangcheng.mall.catalog.domain.SkuStatus;
import com.shangcheng.mall.catalog.mapper.ProductMapper;
import com.shangcheng.mall.catalog.mapper.ProductSkuMapper;
import com.shangcheng.mall.catalog.web.CatalogDtos;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class CatalogService implements CatalogQueryService {

    private final ProductMapper productMapper;
    private final ProductSkuMapper skuMapper;
    private final ProductCacheService cacheService;

    public CatalogService(ProductMapper productMapper,
                          ProductSkuMapper skuMapper,
                          ProductCacheService cacheService) {
        this.productMapper = productMapper;
        this.skuMapper = skuMapper;
        this.cacheService = cacheService;
    }

    @Transactional
    public CatalogDtos.ProductDetailResponse createProduct(CatalogDtos.CreateProductRequest req) {
        LocalDateTime now = utcNow();
        ProductEntity product = new ProductEntity();
        product.setName(req.name());
        product.setDescription(req.description());
        product.setStatus(ProductStatus.DRAFT.name());
        product.setCreatedAt(now);
        product.setUpdatedAt(now);
        productMapper.insert(product);

        for (CatalogDtos.CreateSkuRequest skuReq : req.skus()) {
            ProductSkuEntity sku = new ProductSkuEntity();
            sku.setProductId(product.getId());
            sku.setSkuCode(skuReq.skuCode());
            sku.setSkuName(skuReq.skuName());
            sku.setPriceFen(skuReq.priceFen());
            sku.setStatus(SkuStatus.ACTIVE.name());
            sku.setCreatedAt(now);
            sku.setUpdatedAt(now);
            try {
                skuMapper.insert(sku);
            } catch (DuplicateKeyException e) {
                throw CatalogException.conflict("Duplicate skuCode: " + skuReq.skuCode());
            }
        }
        CatalogDtos.ProductDetailResponse detail = loadProductDetailFromDb(product.getId());
        refreshCacheAfterCommit(detail);
        return detail;
    }

    @Transactional
    public CatalogDtos.ProductDetailResponse updateProduct(long productId, CatalogDtos.UpdateProductRequest req) {
        ProductEntity product = productMapper.selectById(productId);
        if (product == null) {
            throw CatalogException.notFound("Product not found: " + productId);
        }
        LocalDateTime now = utcNow();
        product.setName(req.name());
        product.setDescription(req.description());
        product.setUpdatedAt(now);
        productMapper.updateById(product);

        if (req.skus() != null) {
            for (CatalogDtos.UpdateSkuRequest skuReq : req.skus()) {
                ProductSkuEntity sku = skuMapper.selectById(skuReq.skuId());
                if (sku == null || !sku.getProductId().equals(productId)) {
                    throw CatalogException.notFound("SKU not found for product: " + skuReq.skuId());
                }
                sku.setSkuName(skuReq.skuName());
                sku.setPriceFen(skuReq.priceFen());
                sku.setStatus(skuReq.status().name());
                sku.setUpdatedAt(now);
                skuMapper.updateById(sku);
            }
        }
        CatalogDtos.ProductDetailResponse refreshed = loadProductDetailFromDb(productId);
        refreshCacheAfterCommit(refreshed);
        return refreshed;
    }

    @Transactional
    public CatalogDtos.ProductDetailResponse updateStatus(long productId, ProductStatus targetStatus) {
        ProductEntity product = productMapper.selectById(productId);
        if (product == null) {
            throw CatalogException.notFound("Product not found: " + productId);
        }
        product.setStatus(targetStatus.name());
        product.setUpdatedAt(utcNow());
        productMapper.updateById(product);

        CatalogDtos.ProductDetailResponse refreshed = loadProductDetailFromDb(productId);
        refreshCacheAfterCommit(refreshed);
        return refreshed;
    }

    public CatalogDtos.ProductDetailResponse getProductDetail(long productId) {
        return cacheService.get(productId).orElseGet(() -> {
            CatalogDtos.ProductDetailResponse detail = loadProductDetailFromDb(productId);
            cacheService.put(detail);
            return detail;
        });
    }

    @Transactional(readOnly = true)
    public List<CatalogDtos.ProductDetailResponse> listOnSaleProducts(int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        return productMapper.findOnSalePage(safePage * safeSize, safeSize).stream()
                .map(p -> toDetail(p, skuMapper.findByProductId(p.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CatalogDtos.ProductDetailResponse> listAdminProducts(String status, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        String normalizedStatus = null;
        if (status != null && !status.isBlank()) {
            try {
                normalizedStatus = ProductStatus.valueOf(status.trim().toUpperCase()).name();
            } catch (IllegalArgumentException ex) {
                throw CatalogException.badRequest("Invalid product status: " + status);
            }
        }
        return productMapper.findAdminPage(normalizedStatus, safePage * safeSize, safeSize).stream()
                .map(p -> toDetail(p, skuMapper.findByProductId(p.getId())))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, CatalogSkuSnapshot> getSkuSnapshotsFromDb(Collection<Long> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<ProductSkuMapper.SkuSnapshotRow> rows = skuMapper.findSnapshotRowsBySkuIds(skuIds);
        Map<Long, CatalogSkuSnapshot> result = new HashMap<>(rows.size());
        for (ProductSkuMapper.SkuSnapshotRow row : rows) {
            boolean sellable = ProductStatus.ON_SALE.name().equals(row.getProductStatus())
                    && SkuStatus.ACTIVE.name().equals(row.getSkuStatus());
            result.put(row.getSkuId(), new CatalogSkuSnapshot(
                    row.getSkuId(),
                    row.getProductName(),
                    row.getSkuName(),
                    sellable,
                    row.getPriceFen()));
        }
        return result;
    }

    private CatalogDtos.ProductDetailResponse loadProductDetailFromDb(long productId) {
        ProductEntity product = productMapper.selectById(productId);
        if (product == null) {
            throw CatalogException.notFound("Product not found: " + productId);
        }
        List<ProductSkuEntity> skus = skuMapper.findByProductId(productId);
        return toDetail(product, skus);
    }

    private CatalogDtos.ProductDetailResponse toDetail(ProductEntity product, List<ProductSkuEntity> skus) {
        List<CatalogDtos.SkuResponse> skuResponses = skus.stream()
                .map(s -> new CatalogDtos.SkuResponse(
                        s.getId(),
                        s.getSkuCode(),
                        s.getSkuName(),
                        s.getPriceFen(),
                        SkuStatus.valueOf(s.getStatus())))
                .toList();
        return new CatalogDtos.ProductDetailResponse(
                product.getId(),
                product.getName(),
                product.getDescription(),
                ProductStatus.valueOf(product.getStatus()),
                skuResponses);
    }

    private void refreshCacheAfterCommit(CatalogDtos.ProductDetailResponse detail) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    cacheService.put(detail);
                }
            });
        } else {
            cacheService.put(detail);
        }
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(Instant.now().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }
}
