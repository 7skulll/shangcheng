package com.shangcheng.mall.catalog.service;

import java.util.Optional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.catalog.config.CatalogProperties;
import com.shangcheng.mall.catalog.web.CatalogDtos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
@EnableConfigurationProperties(CatalogProperties.class)
public class ProductCacheService {

    private static final Logger log = LoggerFactory.getLogger(ProductCacheService.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final CatalogProperties properties;

    public ProductCacheService(StringRedisTemplate redisTemplate,
                               ObjectMapper objectMapper,
                               CatalogProperties properties) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public Optional<CatalogDtos.ProductDetailResponse> get(long productId) {
        String raw = redisTemplate.opsForValue().get(cacheKey(productId));
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(raw, CatalogDtos.ProductDetailResponse.class));
        } catch (JsonProcessingException e) {
            log.warn("Corrupted catalog cache entry for productId={}, evicting", productId, e);
            evict(productId);
            return Optional.empty();
        }
    }

    public void put(CatalogDtos.ProductDetailResponse detail) {
        try {
            String json = objectMapper.writeValueAsString(detail);
            redisTemplate.opsForValue().set(cacheKey(detail.productId()), json, properties.getCacheTtl());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize product detail for cache", e);
        }
    }

    public void evict(long productId) {
        redisTemplate.delete(cacheKey(productId));
    }

    public String cacheKey(long productId) {
        return properties.getCacheKeyPrefix() + productId;
    }
}
