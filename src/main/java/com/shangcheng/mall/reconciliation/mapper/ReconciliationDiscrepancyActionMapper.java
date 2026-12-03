package com.shangcheng.mall.reconciliation.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.reconciliation.domain.ReconciliationDiscrepancyActionEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReconciliationDiscrepancyActionMapper extends BaseMapper<ReconciliationDiscrepancyActionEntity> {

    @Select("SELECT * FROM reconciliation_discrepancy_action WHERE discrepancy_id = #{discrepancyId} ORDER BY id ASC")
    List<ReconciliationDiscrepancyActionEntity> findByDiscrepancyId(@Param("discrepancyId") long discrepancyId);
}
