package com.shangcheng.mall.catalog.mapper;

import java.util.Collection;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.catalog.domain.ProductSkuEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ProductSkuMapper extends BaseMapper<ProductSkuEntity> {

    @Select("SELECT * FROM product_sku WHERE product_id = #{productId} ORDER BY id ASC")
    List<ProductSkuEntity> findByProductId(@Param("productId") long productId);

    @Select("""
            <script>
            SELECT s.id AS skuId,
                   p.name AS productName,
                   s.sku_name AS skuName,
                   p.status AS productStatus,
                   s.status AS skuStatus,
                   s.price_fen AS priceFen
            FROM product_sku s
            INNER JOIN product p ON p.id = s.product_id
            WHERE s.id IN
            <foreach collection="skuIds" item="id" open="(" separator="," close=")">
                #{id}
            </foreach>
            </script>
            """)
    List<SkuSnapshotRow> findSnapshotRowsBySkuIds(@Param("skuIds") Collection<Long> skuIds);

    class SkuSnapshotRow {
        private Long skuId;
        private String productName;
        private String skuName;
        private String productStatus;
        private String skuStatus;
        private Long priceFen;

        public Long getSkuId() {
            return skuId;
        }

        public void setSkuId(Long skuId) {
            this.skuId = skuId;
        }

        public String getProductName() {
            return productName;
        }

        public void setProductName(String productName) {
            this.productName = productName;
        }

        public String getSkuName() {
            return skuName;
        }

        public void setSkuName(String skuName) {
            this.skuName = skuName;
        }

        public String getProductStatus() {
            return productStatus;
        }

        public void setProductStatus(String productStatus) {
            this.productStatus = productStatus;
        }

        public String getSkuStatus() {
            return skuStatus;
        }

        public void setSkuStatus(String skuStatus) {
            this.skuStatus = skuStatus;
        }

        public Long getPriceFen() {
            return priceFen;
        }

        public void setPriceFen(Long priceFen) {
            this.priceFen = priceFen;
        }
    }
}
