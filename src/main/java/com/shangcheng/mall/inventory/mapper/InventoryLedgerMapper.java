package com.shangcheng.mall.inventory.mapper;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.inventory.domain.InventoryLedgerEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface InventoryLedgerMapper extends BaseMapper<InventoryLedgerEntity> {

    @Insert("""
            INSERT IGNORE INTO inventory_ledger
            (biz_no, sku_id, action_type, quantity, available_delta, reserved_delta, created_at)
            VALUES (#{bizNo}, #{skuId}, #{actionType}, #{quantity}, #{availableDelta}, #{reservedDelta}, #{createdAt})
            """)
    int insertIgnore(@Param("bizNo") String bizNo,
                     @Param("skuId") long skuId,
                     @Param("actionType") String actionType,
                     @Param("quantity") int quantity,
                     @Param("availableDelta") int availableDelta,
                     @Param("reservedDelta") int reservedDelta,
                     @Param("createdAt") LocalDateTime createdAt);

    @Select("""
            SELECT COUNT(*) FROM inventory_ledger
            WHERE biz_no = #{bizNo} AND action_type = #{actionType}
            """)
    int countByBizNoAndActionType(@Param("bizNo") String bizNo, @Param("actionType") String actionType);
}
