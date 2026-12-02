package com.shangcheng.mall.inventory.mapper;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.inventory.domain.SkuInventoryEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SkuInventoryMapper extends BaseMapper<SkuInventoryEntity> {

    @Update("""
            UPDATE sku_inventory
            SET available_qty = available_qty - #{qty},
                reserved_qty = reserved_qty + #{qty},
                version = version + 1,
                updated_at = #{now}
            WHERE sku_id = #{skuId}
              AND available_qty >= #{qty}
            """)
    int reserve(@Param("skuId") long skuId, @Param("qty") int qty, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE sku_inventory
            SET reserved_qty = reserved_qty - #{qty},
                version = version + 1,
                updated_at = #{now}
            WHERE sku_id = #{skuId}
              AND reserved_qty >= #{qty}
            """)
    int confirm(@Param("skuId") long skuId, @Param("qty") int qty, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE sku_inventory
            SET reserved_qty = reserved_qty - #{qty},
                available_qty = available_qty + #{qty},
                version = version + 1,
                updated_at = #{now}
            WHERE sku_id = #{skuId}
              AND reserved_qty >= #{qty}
            """)
    int release(@Param("skuId") long skuId, @Param("qty") int qty, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE sku_inventory
            SET available_qty = available_qty + #{qty},
                version = version + 1,
                updated_at = #{now}
            WHERE sku_id = #{skuId}
            """)
    int restock(@Param("skuId") long skuId, @Param("qty") int qty, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE sku_inventory
            SET available_qty = #{availableQty},
                version = version + 1,
                updated_at = #{now}
            WHERE sku_id = #{skuId}
              AND reserved_qty = 0
            """)
    int resetUnreserved(@Param("skuId") long skuId,
                        @Param("availableQty") int availableQty,
                        @Param("now") LocalDateTime now);
}
