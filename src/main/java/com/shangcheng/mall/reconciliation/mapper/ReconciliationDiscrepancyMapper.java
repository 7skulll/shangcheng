package com.shangcheng.mall.reconciliation.mapper;

import java.time.LocalDate;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.reconciliation.domain.ReconciliationDiscrepancyEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReconciliationDiscrepancyMapper extends BaseMapper<ReconciliationDiscrepancyEntity> {

    @Select("SELECT * FROM reconciliation_discrepancy WHERE discrepancy_no = #{discrepancyNo}")
    ReconciliationDiscrepancyEntity findByDiscrepancyNo(@Param("discrepancyNo") String discrepancyNo);

    @Select("SELECT * FROM reconciliation_discrepancy WHERE discrepancy_no = #{discrepancyNo} FOR UPDATE")
    ReconciliationDiscrepancyEntity findByDiscrepancyNoForUpdate(@Param("discrepancyNo") String discrepancyNo);

    @Select("SELECT * FROM reconciliation_discrepancy WHERE batch_id = #{batchId} ORDER BY id ASC")
    List<ReconciliationDiscrepancyEntity> findByBatchId(@Param("batchId") long batchId);

    @Select("""
            <script>
            SELECT d.* FROM reconciliation_discrepancy d
            <if test="batchNo != null and batchNo != ''">
                INNER JOIN reconciliation_batch b ON b.id = d.batch_id
            </if>
            <where>
                <if test="batchNo != null and batchNo != ''">
                    AND b.batch_no = #{batchNo}
                </if>
                <if test="channel != null and channel != ''">
                    AND d.channel = #{channel}
                </if>
                <if test="merchantId != null and merchantId != ''">
                    AND d.merchant_id = #{merchantId}
                </if>
                <if test="billDate != null">
                    AND d.bill_date = #{billDate}
                </if>
                <if test="bizType != null and bizType != ''">
                    AND d.biz_type = #{bizType}
                </if>
                <if test="discrepancyType != null and discrepancyType != ''">
                    AND d.discrepancy_type = #{discrepancyType}
                </if>
                <if test="status != null and status != ''">
                    AND d.status = #{status}
                </if>
            </where>
            ORDER BY d.id ASC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<ReconciliationDiscrepancyEntity> listDiscrepancies(@Param("batchNo") String batchNo,
                                                            @Param("channel") String channel,
                                                            @Param("merchantId") String merchantId,
                                                            @Param("billDate") LocalDate billDate,
                                                            @Param("bizType") String bizType,
                                                            @Param("discrepancyType") String discrepancyType,
                                                            @Param("status") String status,
                                                            @Param("offset") int offset,
                                                            @Param("limit") int limit);
}
